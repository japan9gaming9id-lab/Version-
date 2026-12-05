package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.ui.BackupWarningType
import com.example.ui.DashboardState
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.EntriesPerDayChartCard
import com.example.ui.components.LoadingStateBox
import com.example.ui.components.MonthlyCommissionChartCard
import com.example.ui.components.PaidVsPendingDoughnutCard
import com.example.ui.components.TopDoctorsChartCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

@Composable
fun DashboardScreen(
    state: DashboardState,
    onNewEntry: () -> Unit,
    onOpenDoctorCommission: () -> Unit,
    onOpenAllDoctorsCommission: () -> Unit = {},
    onOpenScanRegister: () -> Unit = {},
    onOpenBackup: () -> Unit,
    onOpenDoctorDetail: (String) -> Unit,
    onOpenDoctorLedger: (String) -> Unit = onOpenDoctorDetail,
    onOpenEntries: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.isLoading) {
        LoadingStateBox(modifier = modifier.fillMaxSize())
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("dashboard_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Card: Medico Ultrasound + Total Pending Payout
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_medico_hero_1795515620387),
                        contentDescription = str(R.string.lab_brand_name),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        Color(0xE607364B),
                                        Color(0xCC0B4F6C),
                                        Color(0xB30E7C7B)
                                    )
                                )
                            )
                    )
                    Column(modifier = Modifier.padding(20.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = str(R.string.lab_brand_name),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = str(R.string.lab_brand_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD2F1FC)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = DateUtils.formatDisplayDate(DateUtils.todayIso()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))
                        Text(
                            text = str(R.string.total_pending_payout),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFD2F1FC)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = MoneyUtils.formatPaise(state.totalPendingPayoutPaise),
                            style = MaterialTheme.typography.displaySmall,
                            fontFamily = JetBrainsMono,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onNewEntry,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color(0xFF0B4F6C)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_new_entry_btn")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = str(R.string.new_entry))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = str(R.string.new_entry).removePrefix("+ "),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = onOpenDoctorCommission,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0E7C7B),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_doctor_commission_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = str(R.string.doctor_commission_title))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = str(R.string.doctor_commission_title),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onOpenAllDoctorsCommission,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White.copy(alpha = 0.2f),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_all_doctors_commission_btn")
                            ) {
                                Icon(
                                    Icons.Outlined.Groups,
                                    contentDescription = str(R.string.all_doctors_commission_title),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = str(R.string.all_doctors_commission_title),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = onOpenScanRegister,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White.copy(alpha = 0.2f),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("dashboard_scan_register_btn")
                            ) {
                                Icon(
                                    Icons.Outlined.DocumentScanner,
                                    contentDescription = str(R.string.scan_register_pages_title),
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = str(R.string.scan_register_pages_title),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Backup Warning Banner
        if (state.backupWarning != BackupWarningType.NONE) {
            item {
                val msg = if (state.backupWarning == BackupWarningType.NO_FOLDER) {
                    str(R.string.backup_warning_no_folder)
                } else {
                    str(R.string.backup_warning_stale)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_warning_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = "Backup Warning",
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onOpenBackup) {
                            Icon(
                                imageVector = Icons.Outlined.Backup,
                                contentDescription = str(R.string.backup_warning_action),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(str(R.string.backup_warning_action), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Today's KPI Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KpiCard(
                    title = str(R.string.today_collection),
                    value = MoneyUtils.formatPaise(state.todayCollectionPaise),
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = str(R.string.today_commission),
                    value = MoneyUtils.formatPaise(state.todayCommissionPaise),
                    accent = MedicoAmberTertiary,
                    modifier = Modifier.weight(1f)
                )
                KpiCard(
                    title = str(R.string.today_entries),
                    value = state.todayEntriesCount.toString(),
                    accent = MedicoEmerald,
                    modifier = Modifier.weight(0.75f)
                )
            }
        }

        // Empty State Onboarding Tip if no entries yet
        if (state.recentEntries.isEmpty() && state.pendingDoctors.isEmpty() && state.overpaidDoctors.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.MedicalServices,
                    title = str(R.string.no_data_yet),
                    subtitle = str(R.string.empty_dashboard_tip),
                    actionLabel = str(R.string.new_entry),
                    onAction = onNewEntry
                )
            }
        }

        // 4 Compose Canvas Charts
        item {
            Text(
                text = str(R.string.charts_analytics),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            EntriesPerDayChartCard(
                data = state.entries30Days,
                totalCount = state.entries30DaysTotal,
                peakCount = state.entries30DaysPeak
            )
        }

        item {
            MonthlyCommissionChartCard(data = state.monthlyCommission6M)
        }

        item {
            TopDoctorsChartCard(doctors = state.top5Doctors)
        }

        item {
            PaidVsPendingDoughnutCard(
                paidPaise = state.totalPaidPaise,
                pendingPaise = state.totalPendingPayoutPaise
            )
        }

        // Doctors' Pending Balances
        item {
            SectionTitleRow(title = str(R.string.doctors_pending_balances))
        }

        if (state.pendingDoctors.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = str(R.string.no_data_yet)
                )
            }
        } else {
            items(state.pendingDoctors, key = { it.doctor.id }) { docBal ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDoctorLedger(docBal.doctor.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.People,
                                contentDescription = docBal.doctor.name,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = docBal.doctor.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${docBal.entryCount} entries • ${docBal.doctor.clinic.ifBlank { "Independent" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = MoneyUtils.formatPaise(docBal.pendingPaise),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MedicoAmberTertiary
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "Open doctor detail",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Overpaid Doctors (Advance)
        if (state.overpaidDoctors.isNotEmpty()) {
            item {
                SectionTitleRow(title = str(R.string.overpaid_doctors_title))
            }
            items(state.overpaidDoctors, key = { "overpaid_${it.doctor.id}" }) { docBal ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDoctorLedger(docBal.doctor.id) }
                        .testTag("dashboard_overpaid_${docBal.doctor.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MedicoEmerald.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AccountBalanceWallet,
                                contentDescription = docBal.doctor.name,
                                tint = MedicoEmerald
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = docBal.doctor.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${docBal.entryCount} entries • ${docBal.doctor.clinic.ifBlank { "Independent" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = MoneyUtils.formatBalanceCell(docBal.pendingPaise, compact = true),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MedicoEmerald
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "Open patient-wise ledger",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Recent Entries
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitleRow(title = str(R.string.recent_entries))
                if (state.recentEntries.isNotEmpty()) {
                    TextButton(onClick = onOpenEntries) {
                        Text(str(R.string.nav_entries))
                    }
                }
            }
        }

        if (state.recentEntries.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    title = str(R.string.no_entries_found)
                )
            }
        } else {
            items(state.recentEntries, key = { it.entry.id }) { item ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenEntries() }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "#${item.entry.serialNo}",
                                style = MaterialTheme.typography.labelLarge,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.entry.patientName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val recentDocName = if (item.entry.doctorId == null) {
                                str(R.string.self_no_doctor)
                            } else {
                                state.doctorNamesById[item.entry.doctorId]
                                    ?: item.entry.doctorNameSnapshot.takeIf { it.isNotBlank() && it != "Self / No Doctor" }
                                    ?: "Doctor"
                            }
                            Text(
                                text = "${item.entry.entryDate} • $recentDocName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = MoneyUtils.formatPaise(item.entry.finalCollectedPaise),
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Comm: ${MoneyUtils.formatPaise(item.entry.totalCommissionPaise)}",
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

@Composable
private fun KpiCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionTitleRow(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp)
    )
}
