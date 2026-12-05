package com.example.backup

import androidx.room.withTransaction
import com.example.data.catalog.StandardDoctors
import com.example.data.catalog.StandardTests
import com.example.data.local.AppDatabase
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.local.entity.EntryCommissionEntity
import com.example.data.local.entity.EntryTestEntity
import com.example.data.local.entity.LockedMonthEntity
import com.example.data.local.entity.PatientEntryEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.SerialCounterEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.data.repository.LabRepository
import com.example.domain.AccountSummaryData
import com.example.domain.AllDoctorsCommissionReport
import com.example.domain.DoctorCommissionReport
import com.example.domain.MoneyUtils
import com.example.domain.PaymentReportRow
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

class CsvValidationException(message: String) : IllegalArgumentException(message)

enum class RestoreMode {
    REPLACE_ALL,
    MERGE_SKIP_DUPLICATES
}

data class ParsedBackupPayload(
    val settings: CommissionSettingsEntity?,
    val doctors: List<DoctorEntity>,
    val tests: List<TestCatalogEntity>,
    val doctorTestRates: List<DoctorTestRateEntity>,
    val entries: List<PatientEntryEntity>,
    val entryTests: List<EntryTestEntity>,
    val entryCommissions: List<EntryCommissionEntity>,
    val payments: List<PaymentEntity>,
    val lockedMonths: List<LockedMonthEntity>,
    val serialCounters: List<SerialCounterEntity>,
    val auditLogs: List<AuditLogEntity>
)

data class BackupPreviewCounts(
    val doctorsCount: Int,
    val testsCount: Int,
    val ratesCount: Int,
    val entriesCount: Int,
    val paymentsCount: Int,
    val lockedMonthsCount: Int,
    val auditLogsCount: Int
)

data class RestoreMergePreview(
    val counts: BackupPreviewCounts,
    val payload: ParsedBackupPayload,
    val doctorsNew: Int,
    val doctorsSkipped: Int,
    val testsNew: Int,
    val testsSkipped: Int
)

class CsvBackupManager(
    private val db: AppDatabase,
    private val repository: LabRepository
) {
    companion object {
        const val HEADER_VERSION = "# MEDICO_ULTRASOUND_BACKUP_V1"
        private const val SECTION_PREFIX = "## SECTION:"

        fun parseAndValidate(csvContent: String): Pair<BackupPreviewCounts, ParsedBackupPayload> {
            return parseAndValidateInternal(csvContent)
        }

        fun exportDoctorCommissionCsv(
            report: DoctorCommissionReport,
            groupByDoctor: Boolean = false
        ): String {
            val sb = StringBuilder()
            sb.append('\uFEFF')
            sb.appendLine(encodeRow(listOf("MEDICO ULTRASOUND — DOCTOR COMMISSION STATEMENT")))
            if (report.isAllDoctors) {
                val meta = mutableListOf(
                    "Doctor", "All Doctors",
                    "Doctors", report.totalDoctors.toString()
                )
                if (groupByDoctor) {
                    meta.add("Grouped By Doctor")
                    meta.add("Yes")
                }
                sb.appendLine(encodeRow(meta))
            } else {
                sb.appendLine(encodeRow(listOf("Doctor", report.doctor.name, "Clinic", report.doctor.clinic, "Phone", report.doctor.phone)))
            }
            sb.appendLine(encodeRow(listOf("Period", "${report.fromDate} to ${report.toDate}", "Department", report.departmentFilter.name)))
            sb.appendLine(
                encodeRow(
                    if (report.isAllDoctors) {
                        val overallLbl = if (report.overallPendingPaise < 0L) "Overpaid Due" else "Pending Due"
                        val overallVal = if (report.overallPendingPaise < 0L) {
                            MoneyUtils.formatPaise(-report.overallPendingPaise, false)
                        } else {
                            MoneyUtils.formatPaise(report.overallPendingPaise, false)
                        }
                        listOf(
                            "Total Doctors", report.totalDoctors.toString(),
                            "Total Patients", report.totalPatients.toString(),
                            "Total Tests", report.totalTests.toString(),
                            "Total Billed", MoneyUtils.formatPaise(report.totalBilledPaise, false),
                            "Total Commission", MoneyUtils.formatPaise(report.totalCommissionPaise, false),
                            "Paid (Range)", MoneyUtils.formatPaise(report.paidInRangePaise, false),
                            overallLbl, overallVal
                        )
                    } else {
                        val rangeLbl = if (report.rangePendingPaise < 0L) "Overpaid (Range)" else "Pending (Range)"
                        val rangeVal = if (report.rangePendingPaise < 0L) {
                            MoneyUtils.formatPaise(-report.rangePendingPaise, false)
                        } else {
                            MoneyUtils.formatPaise(report.rangePendingPaise, false)
                        }
                        val overallLbl = if (report.overallPendingPaise < 0L) "Overpaid (Overall)" else "Pending (Overall)"
                        val overallVal = if (report.overallPendingPaise < 0L) {
                            MoneyUtils.formatPaise(-report.overallPendingPaise, false)
                        } else {
                            MoneyUtils.formatPaise(report.overallPendingPaise, false)
                        }
                        listOf(
                            "Total Patients", report.totalPatients.toString(),
                            "Total Tests", report.totalTests.toString(),
                            "Total Billed", MoneyUtils.formatPaise(report.totalBilledPaise, false),
                            "Total Commission", MoneyUtils.formatPaise(report.totalCommissionPaise, false),
                            "Paid (Range)", MoneyUtils.formatPaise(report.paidInRangePaise, false),
                            rangeLbl, rangeVal,
                            overallLbl, overallVal
                        )
                    }
                )
            )
            sb.appendLine(
                encodeRow(
                    listOf(
                        "USG Tests", report.departmentSplit.usgTestCount.toString(),
                        "USG Billed", MoneyUtils.formatPaise(report.departmentSplit.usgBilledPaise, false),
                        "USG Commission", MoneyUtils.formatPaise(report.departmentSplit.usgCommissionPaise, false),
                        "Pathology Tests", report.departmentSplit.pathologyTestCount.toString(),
                        "Pathology Billed", MoneyUtils.formatPaise(report.departmentSplit.pathologyBilledPaise, false),
                        "Pathology Commission", MoneyUtils.formatPaise(report.departmentSplit.pathologyCommissionPaise, false),
                        "X-Ray Tests", report.departmentSplit.xrayTestCount.toString(),
                        "X-Ray Billed", MoneyUtils.formatPaise(report.departmentSplit.xrayBilledPaise, false),
                        "X-Ray Commission", MoneyUtils.formatPaise(report.departmentSplit.xrayCommissionPaise, false)
                    )
                )
            )
            sb.appendLine()

            if (report.isAllDoctors && groupByDoctor) {
                val sortedDocs = report.doctorGroups
                    .filter { it.rows.isNotEmpty() }
                    .sortedWith(
                        compareBy<com.example.domain.DoctorCommissionDoctorGroup> { it.doctor.name.trim().lowercase() }
                            .thenBy { it.doctor.clinic.trim().lowercase() }
                    )
                sortedDocs.forEach { docGroup ->
                    sb.appendLine(encodeRow(listOf("Doctor", docGroup.doctor.name, "Address", docGroup.doctor.clinic)))
                    sb.appendLine(
                        encodeRow(
                            listOf(
                                "Sr. No.",
                                "Date",
                                "Patient Name",
                                "Tests Performed",
                                "Total Price",
                                "Total Commission"
                            )
                        )
                    )
                    var perDocSr = 0
                    docGroup.rows
                        .sortedWith(
                            compareBy<com.example.domain.DoctorCommissionPatientRow> { it.entryDate }
                                .thenBy { it.serialNo }
                        )
                        .forEach { row ->
                            perDocSr++
                            sb.appendLine(
                                encodeRow(
                                    listOf(
                                        perDocSr.toString(),
                                        row.entryDate,
                                        row.patientName,
                                        row.testsSummary,
                                        MoneyUtils.paiseToEditableRupees(row.billedPaise),
                                        MoneyUtils.paiseToEditableRupees(row.commissionPaise)
                                    )
                                )
                            )
                        }
                    sb.appendLine(
                        encodeRow(
                            listOf(
                                "",
                                "",
                                "Doctor Total",
                                "${docGroup.patientCount} patients, ${docGroup.testCount} tests",
                                MoneyUtils.paiseToEditableRupees(docGroup.totalBilledPaise),
                                MoneyUtils.paiseToEditableRupees(docGroup.totalCommissionPaise)
                            )
                        )
                    )
                    sb.appendLine()
                }
                if (report.totalPatients > 0) {
                    sb.appendLine(
                        encodeRow(
                            listOf(
                                "",
                                "",
                                "GRAND TOTAL",
                                "${report.totalDoctors} doctors, ${report.totalPatients} patients, ${report.totalTests} tests",
                                MoneyUtils.paiseToEditableRupees(report.totalBilledPaise),
                                MoneyUtils.paiseToEditableRupees(report.totalCommissionPaise)
                            )
                        )
                    )
                }
                appendAccountSummaryAndPaymentsCsv(sb, report.accountSummary, report.paymentsInRange, includeDoctorColumn = true)
                return sb.toString()
            }

            if (report.isAllDoctors) {
                sb.appendLine(
                    encodeRow(
                        listOf(
                            "Sr. No.",
                            "Date",
                            "Doctor",
                            "Patient Name",
                            "Tests Performed",
                            "Total Price",
                            "Total Commission"
                        )
                    )
                )
                var runningSr = 0
                report.dateGroupsChronological
                    .sortedBy { it.dateIso }
                    .flatMap { it.rows }
                    .sortedWith(
                        compareBy<com.example.domain.DoctorCommissionPatientRow> { it.entryDate }
                            .thenBy { it.doctorName.trim().lowercase() }
                            .thenBy { it.doctorAddress.trim().lowercase() }
                            .thenBy { it.serialNo }
                    )
                    .forEach { row ->
                        runningSr++
                        val doctorDisplay = if (row.doctorAddress.isNotBlank()) {
                            "${row.doctorName} (${row.doctorAddress})"
                        } else {
                            row.doctorName
                        }
                        sb.appendLine(
                            encodeRow(
                                listOf(
                                    runningSr.toString(),
                                    row.entryDate,
                                    doctorDisplay,
                                    row.patientName,
                                    row.testsSummary,
                                    MoneyUtils.paiseToEditableRupees(row.billedPaise),
                                    MoneyUtils.paiseToEditableRupees(row.commissionPaise)
                                )
                            )
                        )
                    }
                if (report.totalPatients > 0) {
                    sb.appendLine(
                        encodeRow(
                            listOf(
                                "",
                                "",
                                "",
                                "GRAND TOTAL",
                                "${report.totalPatients} patients, ${report.totalTests} tests",
                                MoneyUtils.paiseToEditableRupees(report.totalBilledPaise),
                                MoneyUtils.paiseToEditableRupees(report.totalCommissionPaise)
                            )
                        )
                    )
                }
                appendAccountSummaryAndPaymentsCsv(sb, report.accountSummary, report.paymentsInRange, includeDoctorColumn = true)
                return sb.toString()
            }

            sb.appendLine(
                encodeRow(
                    listOf(
                        "Sr. No.",
                        "Date",
                        "Patient Name",
                        "Tests Performed",
                        "Total Price",
                        "Total Commission"
                    )
                )
            )

            var runningSr = 0
            report.dateGroupsChronological
                .sortedBy { it.dateIso }
                .forEach { group ->
                    group.rows
                        .sortedWith(
                            compareBy<com.example.domain.DoctorCommissionPatientRow> { it.serialNo }
                                .thenBy { it.runningSerialNo }
                        )
                        .forEach { row ->
                            runningSr++
                            sb.appendLine(
                                encodeRow(
                                    listOf(
                                        runningSr.toString(),
                                        row.entryDate,
                                        row.patientName,
                                        row.testsSummary,
                                        MoneyUtils.paiseToEditableRupees(row.billedPaise),
                                        MoneyUtils.paiseToEditableRupees(row.commissionPaise)
                                    )
                                )
                            )
                        }
                }
            if (report.totalPatients > 0) {
                sb.appendLine(
                    encodeRow(
                        listOf(
                            "",
                            "",
                            "GRAND TOTAL",
                            "${report.totalPatients} patients, ${report.totalTests} tests",
                            MoneyUtils.paiseToEditableRupees(report.totalBilledPaise),
                            MoneyUtils.paiseToEditableRupees(report.totalCommissionPaise)
                        )
                    )
                )
            }
            appendAccountSummaryAndPaymentsCsv(sb, report.accountSummary, report.paymentsInRange, includeDoctorColumn = false)
            return sb.toString()
        }

        fun exportAllDoctorsCommissionCsv(report: AllDoctorsCommissionReport): String {
            val sb = StringBuilder()
            sb.append('\uFEFF')
            sb.appendLine(encodeRow(listOf("MEDICO ULTRASOUND — ALL DOCTORS COMMISSION STATEMENT")))
            sb.appendLine(
                encodeRow(
                    listOf(
                        "Period", "${report.fromDate} to ${report.toDate}",
                        "Department", report.departmentFilter.name,
                        "Filter", if (report.onlyWithEntriesInRange) "Only doctors with entries in range" else "All doctors",
                        "Sort", report.sortOption.name
                    )
                )
            )
            val overallLbl = if (report.totalPendingOverallPaise < 0L) "Overpaid (Overall)" else "Pending (Overall)"
            val overallVal = if (report.totalPendingOverallPaise < 0L) {
                MoneyUtils.formatPaise(-report.totalPendingOverallPaise, false)
            } else {
                MoneyUtils.formatPaise(report.totalPendingOverallPaise, false)
            }
            sb.appendLine(
                encodeRow(
                    listOf(
                        "Total Doctors", report.totalDoctors.toString(),
                        "Total Patients", report.totalPatients.toString(),
                        "Total Tests", report.totalTests.toString(),
                        "Total Billed", MoneyUtils.formatPaise(report.totalBilledPaise, false),
                        "Total Commission", MoneyUtils.formatPaise(report.totalCommissionPaise, false),
                        "Paid (Range)", MoneyUtils.formatPaise(report.totalPaidInRangePaise, false),
                        overallLbl, overallVal
                    )
                )
            )
            sb.appendLine()
            sb.appendLine(
                encodeRow(
                    listOf(
                        "Sr. No.",
                        "Doctor Name",
                        "Address",
                        "Patients",
                        "Tests",
                        "Total Billed",
                        "Total Commission",
                        "Paid",
                        "Pending"
                    )
                )
            )
            report.rows.forEach { row ->
                val pendingCell = if (row.pendingOverallPaise < 0L) {
                    "Overpaid ${MoneyUtils.paiseToEditableRupees(-row.pendingOverallPaise)}"
                } else {
                    MoneyUtils.paiseToEditableRupees(row.pendingOverallPaise)
                }
                sb.appendLine(
                    encodeRow(
                        listOf(
                            row.srNo.toString(),
                            row.doctor.name,
                            row.doctor.clinic,
                            row.patientCount.toString(),
                            row.testCount.toString(),
                            MoneyUtils.paiseToEditableRupees(row.billedPaise),
                            MoneyUtils.paiseToEditableRupees(row.commissionPaise),
                            MoneyUtils.paiseToEditableRupees(row.paidInRangePaise),
                            pendingCell
                        )
                    )
                )
            }
            if (report.rows.isNotEmpty()) {
                val grandPendingCell = if (report.totalPendingOverallPaise < 0L) {
                    "Overpaid ${MoneyUtils.paiseToEditableRupees(-report.totalPendingOverallPaise)}"
                } else {
                    MoneyUtils.paiseToEditableRupees(report.totalPendingOverallPaise)
                }
                sb.appendLine(
                    encodeRow(
                        listOf(
                            "",
                            "GRAND TOTAL (${report.totalDoctors} doctors)",
                            "",
                            report.totalPatients.toString(),
                            report.totalTests.toString(),
                            MoneyUtils.paiseToEditableRupees(report.totalBilledPaise),
                            MoneyUtils.paiseToEditableRupees(report.totalCommissionPaise),
                            MoneyUtils.paiseToEditableRupees(report.totalPaidInRangePaise),
                            grandPendingCell
                        )
                    )
                )
            }
            appendAccountSummaryAndPaymentsCsv(sb, report.accountSummary, report.paymentsInRange, includeDoctorColumn = true)
            return sb.toString()
        }

        private fun appendAccountSummaryAndPaymentsCsv(
            sb: StringBuilder,
            summary: AccountSummaryData,
            paymentsInRange: List<PaymentReportRow>,
            includeDoctorColumn: Boolean
        ) {
            sb.appendLine()
            sb.appendLine(encodeRow(listOf("Account summary")))
            val balColLabel = if (summary.overallPendingPaise < 0L) "Overpaid" else "Pending"
            val balColVal = if (summary.overallPendingPaise < 0L) {
                "Overpaid ${MoneyUtils.paiseToEditableRupees(-summary.overallPendingPaise)}"
            } else {
                MoneyUtils.paiseToEditableRupees(summary.overallPendingPaise)
            }
            sb.appendLine(
                encodeRow(
                    listOf("Opening", "Commission (All Time)", "Paid (All Time Net)", "Reversals", balColLabel)
                )
            )
            sb.appendLine(
                encodeRow(
                    listOf(
                        MoneyUtils.paiseToEditableRupees(summary.openingBalancePaise),
                        MoneyUtils.paiseToEditableRupees(summary.allTimeCommissionPaise),
                        MoneyUtils.paiseToEditableRupees(summary.allTimePaidNetPaise),
                        MoneyUtils.paiseToEditableRupees(summary.allTimeReversalsPaise),
                        balColVal
                    )
                )
            )
            sb.appendLine()
            sb.appendLine(encodeRow(listOf("Payments in range")))
            sb.appendLine(
                encodeRow(
                    if (includeDoctorColumn) {
                        listOf("Date", "Method", "Amount", "Doctor", "Reference", "Type")
                    } else {
                        listOf("Date", "Method", "Amount", "Reference", "Type")
                    }
                )
            )
            paymentsInRange.forEach { p ->
                sb.appendLine(
                    encodeRow(
                        if (includeDoctorColumn) {
                            listOf(
                                p.paymentDate,
                                p.method,
                                MoneyUtils.paiseToEditableRupees(p.amountPaise),
                                p.doctorName,
                                p.reference,
                                p.typeLabel
                            )
                        } else {
                            listOf(
                                p.paymentDate,
                                p.method,
                                MoneyUtils.paiseToEditableRupees(p.amountPaise),
                                p.reference,
                                p.typeLabel
                            )
                        }
                    )
                )
            }
        }

        internal fun encodeRow(fields: List<String>): String {
            return fields.joinToString(",") { value ->
                val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
                if (needsQuotes) {
                    "\"${value.replace("\"", "\"\"")}\""
                } else {
                    value
                }
            }
        }

        internal fun parseCsvRecords(input: String): List<List<String>> {
            val records = mutableListOf<List<String>>()
            val currentRow = mutableListOf<String>()
            val field = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < input.length) {
                val c = input[i]
                if (inQuotes) {
                    if (c == '"') {
                        if (i + 1 < input.length && input[i + 1] == '"') {
                            field.append('"')
                            i += 2
                            continue
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(c)
                    }
                } else {
                    when (c) {
                        '"' -> inQuotes = true
                        ',' -> {
                            currentRow.add(field.toString())
                            field.clear()
                        }
                        '\r' -> {
                            if (i + 1 < input.length && input[i + 1] == '\n') i++
                            currentRow.add(field.toString())
                            field.clear()
                            records.add(currentRow.toList())
                            currentRow.clear()
                        }
                        '\n' -> {
                            currentRow.add(field.toString())
                            field.clear()
                            records.add(currentRow.toList())
                            currentRow.clear()
                        }
                        else -> field.append(c)
                    }
                }
                i++
            }
            if (field.isNotEmpty() || currentRow.isNotEmpty()) {
                currentRow.add(field.toString())
                records.add(currentRow.toList())
            }
            return records
        }

        private inline fun <reified T : Enum<T>> parseEnum(s: String, field: String): T = try {
            enumValueOf<T>(s)
        } catch (_: Exception) {
            throw CsvValidationException("Invalid enum value '$s' for $field")
        }

        private fun parseAndValidateInternal(csvContent: String): Pair<BackupPreviewCounts, ParsedBackupPayload> {
            val cleaned = csvContent.removePrefix("\uFEFF")
            val records = parseCsvRecords(cleaned)
            if (records.isEmpty() || records[0].size != 1 || records[0][0].trim() != HEADER_VERSION) {
                throw CsvValidationException("Invalid backup header. Expected $HEADER_VERSION.")
            }

            val sections = mutableMapOf<String, MutableList<List<String>>>()
            var currentSection: String? = null
            for (i in 1 until records.size) {
                val row = records[i]
                if (row.size == 1 && row[0].isEmpty()) continue
                if (row.size == 1 && row[0].startsWith(SECTION_PREFIX)) {
                    currentSection = row[0].removePrefix(SECTION_PREFIX).trim()
                    sections.putIfAbsent(currentSection, mutableListOf())
                } else {
                    val sec = currentSection
                        ?: throw CsvValidationException("Unexpected row before any section header at record ${i + 1}.")
                    sections.getValue(sec).add(row)
                }
            }

            val requiredSections = listOf(
                "SETTINGS", "DOCTORS", "TESTS", "DOCTOR_TEST_RATES",
                "ENTRIES", "ENTRY_TESTS", "ENTRY_COMMISSIONS",
                "PAYMENTS", "LOCKED_MONTHS", "SERIAL_COUNTERS"
            )
            requiredSections.forEach { sec ->
                if (!sections.containsKey(sec) || sections.getValue(sec).isEmpty()) {
                    throw CsvValidationException("Missing required section or header row: $sec")
                }
            }

            fun rowsWithAllowedCols(section: String, vararg allowedCols: Int): Pair<List<String>, List<List<String>>> {
                val all = sections[section] ?: return emptyList<String>() to emptyList()
                if (all.isEmpty()) return emptyList<String>() to emptyList()
                val header = all[0]
                if (!allowedCols.contains(header.size)) {
                    throw CsvValidationException(
                        "Section $section header has ${header.size} columns, expected ${allowedCols.joinToString(" or ")}."
                    )
                }
                val data = all.drop(1)
                data.forEachIndexed { idx, row ->
                    if (row.size != header.size) {
                        throw CsvValidationException("Section $section row ${idx + 1} has ${row.size} columns, expected ${header.size}.")
                    }
                }
                return header to data
            }

            fun rowsFor(section: String, expectedCols: Int): List<List<String>> =
                rowsWithAllowedCols(section, expectedCols).second

            fun parseLong(s: String, field: String): Long =
                s.toLongOrNull() ?: throw CsvValidationException("Invalid integer '$s' for $field")

            fun parseInt(s: String, field: String): Int =
                s.toIntOrNull() ?: throw CsvValidationException("Invalid integer '$s' for $field")

            fun parseBool(s: String, field: String): Boolean = when (s.lowercase()) {
                "true" -> true
                "false" -> false
                else -> throw CsvValidationException("Invalid boolean '$s' for $field")
            }

            val (settingsHeader, settingsRows) = rowsWithAllowedCols("SETTINGS", 5, 6, 7, 9, 19)
            val settings = settingsRows.firstOrNull()?.let { r ->
                when (settingsHeader.size) {
                    5 -> CommissionSettingsEntity(
                        id = r[0].ifBlank { "default" },
                        normalPercentBps = parseInt(r[1], "normalPercentBps"),
                        level2PercentBps = parseInt(r[2], "level2PercentBps"),
                        globalPercentBps = parseInt(r[3], "globalPercentBps"),
                        pathologyPercentBps = 5000,
                        xrayPercentBps = 3000,
                        autoPayOnEntrySave = true,
                        autoPayMethod = PaymentMethod.CASH,
                        updatedAt = parseLong(r[4], "settings.updatedAt")
                    )
                    6 -> CommissionSettingsEntity(
                        id = r[0].ifBlank { "default" },
                        normalPercentBps = parseInt(r[1], "normalPercentBps"),
                        level2PercentBps = parseInt(r[2], "level2PercentBps"),
                        globalPercentBps = parseInt(r[3], "globalPercentBps"),
                        pathologyPercentBps = parseInt(r[4], "pathologyPercentBps"),
                        xrayPercentBps = 3000,
                        autoPayOnEntrySave = true,
                        autoPayMethod = PaymentMethod.CASH,
                        updatedAt = parseLong(r[5], "settings.updatedAt")
                    )
                    7 -> CommissionSettingsEntity(
                        id = r[0].ifBlank { "default" },
                        normalPercentBps = parseInt(r[1], "normalPercentBps"),
                        level2PercentBps = parseInt(r[2], "level2PercentBps"),
                        globalPercentBps = parseInt(r[3], "globalPercentBps"),
                        pathologyPercentBps = parseInt(r[4], "pathologyPercentBps"),
                        xrayPercentBps = parseInt(r[5], "xrayPercentBps"),
                        autoPayOnEntrySave = true,
                        autoPayMethod = PaymentMethod.CASH,
                        updatedAt = parseLong(r[6], "settings.updatedAt")
                    )
                    9 -> CommissionSettingsEntity(
                        id = r[0].ifBlank { "default" },
                        normalPercentBps = parseInt(r[1], "normalPercentBps"),
                        level2PercentBps = parseInt(r[2], "level2PercentBps"),
                        globalPercentBps = parseInt(r[3], "globalPercentBps"),
                        pathologyPercentBps = parseInt(r[4], "pathologyPercentBps"),
                        xrayPercentBps = parseInt(r[5], "xrayPercentBps"),
                        autoPayOnEntrySave = parseBool(r[6], "autoPayOnEntrySave"),
                        autoPayMethod = parseEnum<PaymentMethod>(r[7], "autoPayMethod"),
                        updatedAt = parseLong(r[8], "settings.updatedAt")
                    )
                    else -> CommissionSettingsEntity(
                        id = r[0].ifBlank { "default" },
                        normalPercentBps = parseInt(r[1], "normalPercentBps"),
                        level2PercentBps = parseInt(r[2], "level2PercentBps"),
                        globalPercentBps = parseInt(r[3], "globalPercentBps"),
                        pathologyPercentBps = parseInt(r[4], "pathologyPercentBps"),
                        xrayPercentBps = parseInt(r[5], "xrayPercentBps"),
                        autoPayOnEntrySave = parseBool(r[6], "autoPayOnEntrySave"),
                        autoPayMethod = parseEnum<PaymentMethod>(r[7], "autoPayMethod"),
                        updatedAt = parseLong(r[8], "settings.updatedAt"),
                        normalCommissionType = parseEnum<CommissionRateType>(r[9], "normalCommissionType"),
                        normalFixedPaise = parseLong(r[10], "normalFixedPaise"),
                        level2CommissionType = parseEnum<CommissionRateType>(r[11], "level2CommissionType"),
                        level2FixedPaise = parseLong(r[12], "level2FixedPaise"),
                        globalCommissionType = parseEnum<CommissionRateType>(r[13], "globalCommissionType"),
                        globalFixedPaise = parseLong(r[14], "globalFixedPaise"),
                        pathologyCommissionType = parseEnum<CommissionRateType>(r[15], "pathologyCommissionType"),
                        pathologyFixedPaise = parseLong(r[16], "pathologyFixedPaise"),
                        xrayCommissionType = parseEnum<CommissionRateType>(r[17], "xrayCommissionType"),
                        xrayFixedPaise = parseLong(r[18], "xrayFixedPaise")
                    )
                }
            }

            val doctors = rowsFor("DOCTORS", 10).map { r ->
                DoctorEntity(
                    id = r[0].ifBlank { throw CsvValidationException("Doctor id cannot be blank") },
                    name = r[1].ifBlank { throw CsvValidationException("Doctor name cannot be blank") },
                    phone = r[2],
                    clinic = r[3],
                    defaultCommissionType = parseEnum<CommissionRateType>(r[4], "defaultCommissionType"),
                    defaultCommissionValue = parseLong(r[5], "defaultCommissionValue"),
                    openingBalancePaise = parseLong(r[6], "openingBalancePaise"),
                    isActive = parseBool(r[7], "doctor.isActive"),
                    createdAt = parseLong(r[8], "doctor.createdAt"),
                    updatedAt = parseLong(r[9], "doctor.updatedAt")
                )
            }

            val (testsHeader, testRows) = rowsWithAllowedCols("TESTS", 8, 9)
            val tests = testRows.map { r ->
                if (testsHeader.size == 8) {
                    TestCatalogEntity(
                        id = r[0].ifBlank { throw CsvValidationException("Test id cannot be blank") },
                        name = r[1].ifBlank { throw CsvValidationException("Test name cannot be blank") },
                        category = r[2],
                        defaultPricePaise = parseLong(r[3], "defaultPricePaise"),
                        level = parseEnum<TestLevel>(r[4], "test.level"),
                        department = TestDepartment.USG,
                        isActive = parseBool(r[5], "test.isActive"),
                        createdAt = parseLong(r[6], "test.createdAt"),
                        updatedAt = parseLong(r[7], "test.updatedAt")
                    )
                } else {
                    TestCatalogEntity(
                        id = r[0].ifBlank { throw CsvValidationException("Test id cannot be blank") },
                        name = r[1].ifBlank { throw CsvValidationException("Test name cannot be blank") },
                        category = r[2],
                        defaultPricePaise = parseLong(r[3], "defaultPricePaise"),
                        level = parseEnum<TestLevel>(r[4], "test.level"),
                        department = parseEnum<TestDepartment>(r[5], "test.department"),
                        isActive = parseBool(r[6], "test.isActive"),
                        createdAt = parseLong(r[7], "test.createdAt"),
                        updatedAt = parseLong(r[8], "test.updatedAt")
                    )
                }
            }

            val rates = rowsFor("DOCTOR_TEST_RATES", 6).map { r ->
                DoctorTestRateEntity(
                    id = r[0].ifBlank { throw CsvValidationException("Rate id cannot be blank") },
                    doctorId = r[1],
                    testId = r[2],
                    commissionType = parseEnum<CommissionRateType>(r[3], "rate.commissionType"),
                    commissionValue = parseLong(r[4], "rate.commissionValue"),
                    updatedAt = parseLong(r[5], "rate.updatedAt")
                )
            }

            val entries = rowsFor("ENTRIES", 18).map { r ->
                PatientEntryEntity(
                    id = r[0].ifBlank { throw CsvValidationException("Entry id cannot be blank") },
                    entryDate = r[1],
                    serialNo = parseInt(r[2], "entry.serialNo"),
                    patientName = r[3],
                    patientAge = r[4].takeIf { it.isNotBlank() }?.let { parseInt(it, "patientAge") },
                    patientGender = parseEnum<Gender>(r[5], "patientGender"),
                    patientMobile = r[6],
                    doctorId = r[7].takeIf { it.isNotBlank() },
                    doctorNameSnapshot = r[8],
                    totalOriginalPricePaise = parseLong(r[9], "totalOriginalPricePaise"),
                    discountPaise = parseLong(r[10], "discountPaise"),
                    finalCollectedPaise = parseLong(r[11], "finalCollectedPaise"),
                    totalCommissionPaise = parseLong(r[12], "totalCommissionPaise"),
                    manualOverrideType = parseEnum<CommissionRateType>(r[13], "manualOverrideType"),
                    manualOverrideValue = parseLong(r[14], "manualOverrideValue"),
                    notes = r[15],
                    createdAt = parseLong(r[16], "entry.createdAt"),
                    updatedAt = parseLong(r[17], "entry.updatedAt")
                )
            }

            val (entryTestsHeader, entryTestsRows) = rowsWithAllowedCols("ENTRY_TESTS", 9, 10)
            val entryTests = entryTestsRows.map { r ->
                if (entryTestsHeader.size == 9) {
                    EntryTestEntity(
                        id = r[0].ifBlank { throw CsvValidationException("EntryTest id cannot be blank") },
                        entryId = r[1],
                        testId = r[2].takeIf { it.isNotBlank() },
                        testNameSnapshot = r[3],
                        categorySnapshot = r[4],
                        levelSnapshot = parseEnum<TestLevel>(r[5], "entryTest.levelSnapshot"),
                        departmentSnapshot = TestDepartment.USG,
                        catalogPricePaise = parseLong(r[6], "catalogPricePaise"),
                        entryPricePaise = parseLong(r[7], "entryPricePaise"),
                        updatedAt = parseLong(r[8], "entryTest.updatedAt")
                    )
                } else {
                    EntryTestEntity(
                        id = r[0].ifBlank { throw CsvValidationException("EntryTest id cannot be blank") },
                        entryId = r[1],
                        testId = r[2].takeIf { it.isNotBlank() },
                        testNameSnapshot = r[3],
                        categorySnapshot = r[4],
                        levelSnapshot = parseEnum<TestLevel>(r[5], "entryTest.levelSnapshot"),
                        departmentSnapshot = parseEnum<TestDepartment>(r[6], "entryTest.departmentSnapshot"),
                        catalogPricePaise = parseLong(r[7], "catalogPricePaise"),
                        entryPricePaise = parseLong(r[8], "entryPricePaise"),
                        updatedAt = parseLong(r[9], "entryTest.updatedAt")
                    )
                }
            }

            val (entryCommHeader, entryCommRows) = rowsWithAllowedCols("ENTRY_COMMISSIONS", 10, 11)
            val entryCommissions = entryCommRows.map { r ->
                val rule = parseEnum<CommissionRuleSource>(r[4], "sourceRule")
                val commSource = if (entryCommHeader.size >= 11) {
                    parseEnum<com.example.data.model.CommissionSource>(r[10], "commissionSource")
                } else if (rule == CommissionRuleSource.MANUAL_LINE || rule == CommissionRuleSource.MANUAL_OVERRIDE) {
                    com.example.data.model.CommissionSource.MANUAL
                } else {
                    com.example.data.model.CommissionSource.AUTO
                }
                EntryCommissionEntity(
                    id = r[0].ifBlank { throw CsvValidationException("EntryCommission id cannot be blank") },
                    entryId = r[1],
                    entryTestId = r[2],
                    doctorId = r[3].takeIf { it.isNotBlank() },
                    sourceRule = rule,
                    rateType = parseEnum<CommissionRateType>(r[5], "rateType"),
                    rateValue = parseLong(r[6], "rateValue"),
                    basePricePaise = parseLong(r[7], "basePricePaise"),
                    commissionPaise = parseLong(r[8], "commissionPaise"),
                    updatedAt = parseLong(r[9], "entryCommission.updatedAt"),
                    commissionSource = commSource
                )
            }

            val (paymentsHeader, paymentRows) = rowsWithAllowedCols("PAYMENTS", 11, 13)
            val payments = paymentRows.map { r ->
                if (paymentsHeader.size == 11) {
                    PaymentEntity(
                        id = r[0].ifBlank { throw CsvValidationException("Payment id cannot be blank") },
                        doctorId = r[1],
                        paymentDate = r[2],
                        amountPaise = parseLong(r[3], "payment.amountPaise"),
                        method = parseEnum<PaymentMethod>(r[4], "payment.method"),
                        reference = r[5],
                        notes = r[6],
                        isReversal = parseBool(r[7], "payment.isReversal"),
                        reversedPaymentId = r[8].takeIf { it.isNotBlank() },
                        entryId = null,
                        source = PaymentSource.MANUAL,
                        createdAt = parseLong(r[9], "payment.createdAt"),
                        updatedAt = parseLong(r[10], "payment.updatedAt")
                    )
                } else {
                    PaymentEntity(
                        id = r[0].ifBlank { throw CsvValidationException("Payment id cannot be blank") },
                        doctorId = r[1],
                        paymentDate = r[2],
                        amountPaise = parseLong(r[3], "payment.amountPaise"),
                        method = parseEnum<PaymentMethod>(r[4], "payment.method"),
                        reference = r[5],
                        notes = r[6],
                        isReversal = parseBool(r[7], "payment.isReversal"),
                        reversedPaymentId = r[8].takeIf { it.isNotBlank() },
                        entryId = r[9].takeIf { it.isNotBlank() },
                        source = parseEnum<PaymentSource>(r[10], "payment.source"),
                        createdAt = parseLong(r[11], "payment.createdAt"),
                        updatedAt = parseLong(r[12], "payment.updatedAt")
                    )
                }
            }

            val lockedMonths = rowsFor("LOCKED_MONTHS", 4).map { r ->
                LockedMonthEntity(
                    id = r[0].ifBlank { throw CsvValidationException("LockedMonth id cannot be blank") },
                    monthKey = r[1],
                    lockedAt = parseLong(r[2], "lockedAt"),
                    updatedAt = parseLong(r[3], "lockedMonth.updatedAt")
                )
            }

            val serialCounters = rowsFor("SERIAL_COUNTERS", 4).map { r ->
                SerialCounterEntity(
                    id = r[0].ifBlank { throw CsvValidationException("SerialCounter id cannot be blank") },
                    entryDate = r[1],
                    highestSerial = parseInt(r[2], "highestSerial"),
                    updatedAt = parseLong(r[3], "serialCounter.updatedAt")
                )
            }

            val auditLogs = if (sections.containsKey("AUDIT_LOGS")) {
                rowsFor("AUDIT_LOGS", 8).map { r ->
                    AuditLogEntity(
                        id = r[0].ifBlank { throw CsvValidationException("AuditLog id cannot be blank") },
                        action = parseEnum<AuditAction>(r[1], "audit.action"),
                        entityType = r[2],
                        entityId = r[3],
                        summary = r[4],
                        snapshotJson = r[5],
                        createdAt = parseLong(r[6], "audit.createdAt"),
                        updatedAt = parseLong(r[7], "audit.updatedAt")
                    )
                }
            } else {
                emptyList()
            }

            val payload = ParsedBackupPayload(
                settings = settings,
                doctors = doctors,
                tests = tests,
                doctorTestRates = rates,
                entries = entries,
                entryTests = entryTests,
                entryCommissions = entryCommissions,
                payments = payments,
                lockedMonths = lockedMonths,
                serialCounters = serialCounters,
                auditLogs = auditLogs
            )
            val preview = BackupPreviewCounts(
                doctorsCount = doctors.size,
                testsCount = tests.size,
                ratesCount = rates.size,
                entriesCount = entries.size,
                paymentsCount = payments.size,
                lockedMonthsCount = lockedMonths.size,
                auditLogsCount = auditLogs.size
            )
            return preview to payload
        }
    }

    suspend fun computeRestoreMergePreview(
        counts: BackupPreviewCounts,
        payload: ParsedBackupPayload
    ): RestoreMergePreview {
        val existingDoctors = db.doctorDao().getAll()
        val existingTests = db.testCatalogDao().getAll()

        val seenDocIds = existingDoctors.mapTo(HashSet()) { it.id }
        val seenDocKeys = existingDoctors.mapTo(HashSet()) {
            StandardDoctors.doctorKey(it.name, it.clinic)
        }
        var doctorsNew = 0
        var doctorsSkipped = 0
        payload.doctors.forEach { doc ->
            val key = StandardDoctors.doctorKey(doc.name, doc.clinic)
            if (!seenDocIds.contains(doc.id) && !seenDocKeys.contains(key)) {
                seenDocIds.add(doc.id)
                seenDocKeys.add(key)
                doctorsNew++
            } else {
                doctorsSkipped++
            }
        }

        val seenTestIds = existingTests.mapTo(HashSet()) { it.id }
        val seenTestKeys = existingTests.mapTo(HashSet()) {
            StandardTests.testKey(it.department, it.name)
        }
        var testsNew = 0
        var testsSkipped = 0
        payload.tests.forEach { test ->
            val key = StandardTests.testKey(test.department, test.name)
            if (!seenTestIds.contains(test.id) && !seenTestKeys.contains(key)) {
                seenTestIds.add(test.id)
                seenTestKeys.add(key)
                testsNew++
            } else {
                testsSkipped++
            }
        }

        return RestoreMergePreview(
            counts = counts,
            payload = payload,
            doctorsNew = doctorsNew,
            doctorsSkipped = doctorsSkipped,
            testsNew = testsNew,
            testsSkipped = testsSkipped
        )
    }

    suspend fun exportToCsv(): String {
        val settings = repository.getSettings()
        val rawDoctors = db.doctorDao().getAll()
        val rawTests = db.testCatalogDao().getAll()
        val rawRates = db.doctorTestRateDao().getAll()
        val rawEntries = db.patientEntryDao().getAllEntries()
        val rawEntryTests = db.patientEntryDao().getAllEntryTests()
        val rawEntryCommissions = db.patientEntryDao().getAllEntryCommissions()
        val rawPayments = db.paymentDao().getAll()
        val lockedMonths = db.lockedMonthDao().getAll()
        val serialCounters = db.serialCounterDao().getAll()
        val auditLogs = db.auditLogDao().getAll()

        val entryCountByDoc = rawEntries.mapNotNull { it.doctorId }.groupingBy { it }.eachCount()
        val paymentCountByDoc = rawPayments.groupingBy { it.doctorId }.eachCount()
        val rateCountByDoc = rawRates.groupingBy { it.doctorId }.eachCount()

        val docIdMap = HashMap<String, String>(rawDoctors.size)
        val doctors = rawDoctors
            .groupBy { StandardDoctors.doctorKey(it.name, it.clinic) }
            .values
            .map { group ->
                val refCount: (DoctorEntity) -> Int = { d ->
                    (entryCountByDoc[d.id] ?: 0) + (paymentCountByDoc[d.id] ?: 0) + (rateCountByDoc[d.id] ?: 0)
                }
                val sorted = group.sortedWith(
                    compareByDescending<DoctorEntity> { refCount(it) > 0 }
                        .thenByDescending { refCount(it) }
                        .thenBy { it.createdAt }
                        .thenBy { it.id }
                )
                val kept = sorted.first()
                sorted.forEach { d -> docIdMap[d.id] = kept.id }
                val totalOpening = group.sumOf { it.openingBalancePaise }
                if (totalOpening != kept.openingBalancePaise) {
                    kept.copy(openingBalancePaise = totalOpening)
                } else {
                    kept
                }
            }

        val entryTestCountByTest = rawEntryTests.mapNotNull { it.testId }.groupingBy { it }.eachCount()
        val rateCountByTest = rawRates.groupingBy { it.testId }.eachCount()
        val testIdMap = HashMap<String, String>(rawTests.size)
        val tests = rawTests
            .groupBy { StandardTests.testKey(it.department, it.name) }
            .values
            .map { group ->
                val refCount: (TestCatalogEntity) -> Int = { t ->
                    (entryTestCountByTest[t.id] ?: 0) + (rateCountByTest[t.id] ?: 0)
                }
                val sorted = group.sortedWith(
                    compareByDescending<TestCatalogEntity> { refCount(it) > 0 }
                        .thenByDescending { refCount(it) }
                        .thenBy { it.createdAt }
                        .thenBy { it.id }
                )
                val kept = sorted.first()
                sorted.forEach { t -> testIdMap[t.id] = kept.id }
                kept
            }

        val seenRatePairs = HashSet<String>()
        val rates = rawRates
            .map { r ->
                r.copy(
                    doctorId = docIdMap[r.doctorId] ?: r.doctorId,
                    testId = testIdMap[r.testId] ?: r.testId
                )
            }
            .sortedByDescending { it.updatedAt }
            .filter { seenRatePairs.add("${it.doctorId}|${it.testId}") }

        val entries = rawEntries.map { e ->
            e.copy(doctorId = e.doctorId?.let { id -> docIdMap[id] ?: id })
        }
        val entryTests = rawEntryTests.map { et ->
            et.copy(testId = et.testId?.let { id -> testIdMap[id] ?: id })
        }
        val entryCommissions = rawEntryCommissions.map { ec ->
            ec.copy(doctorId = ec.doctorId?.let { id -> docIdMap[id] ?: id })
        }
        val payments = rawPayments.map { p ->
            p.copy(doctorId = docIdMap[p.doctorId] ?: p.doctorId)
        }

        val sb = StringBuilder()
        sb.appendLine(HEADER_VERSION)

        fun writeSection(name: String, header: List<String>, rows: List<List<String>>) {
            sb.appendLine("$SECTION_PREFIX$name")
            sb.appendLine(encodeRow(header))
            rows.forEach { sb.appendLine(encodeRow(it)) }
        }

        writeSection(
            name = "SETTINGS",
            header = listOf(
                "id", "normalPercentBps", "level2PercentBps", "globalPercentBps",
                "pathologyPercentBps", "xrayPercentBps", "autoPayOnEntrySave", "autoPayMethod", "updatedAt",
                "normalCommissionType", "normalFixedPaise",
                "level2CommissionType", "level2FixedPaise",
                "globalCommissionType", "globalFixedPaise",
                "pathologyCommissionType", "pathologyFixedPaise",
                "xrayCommissionType", "xrayFixedPaise"
            ),
            rows = listOf(
                listOf(
                    settings.id,
                    settings.normalPercentBps.toString(),
                    settings.level2PercentBps.toString(),
                    settings.globalPercentBps.toString(),
                    settings.pathologyPercentBps.toString(),
                    settings.xrayPercentBps.toString(),
                    settings.autoPayOnEntrySave.toString(),
                    settings.autoPayMethod.name,
                    settings.updatedAt.toString(),
                    settings.normalCommissionType.name,
                    settings.normalFixedPaise.toString(),
                    settings.level2CommissionType.name,
                    settings.level2FixedPaise.toString(),
                    settings.globalCommissionType.name,
                    settings.globalFixedPaise.toString(),
                    settings.pathologyCommissionType.name,
                    settings.pathologyFixedPaise.toString(),
                    settings.xrayCommissionType.name,
                    settings.xrayFixedPaise.toString()
                )
            )
        )

        writeSection(
            name = "DOCTORS",
            header = listOf(
                "id", "name", "phone", "clinic", "defaultCommissionType",
                "defaultCommissionValue", "openingBalancePaise", "isActive", "createdAt", "updatedAt"
            ),
            rows = doctors.map {
                listOf(
                    it.id, it.name, it.phone, it.clinic, it.defaultCommissionType.name,
                    it.defaultCommissionValue.toString(), it.openingBalancePaise.toString(),
                    it.isActive.toString(), it.createdAt.toString(), it.updatedAt.toString()
                )
            }
        )

        writeSection(
            name = "TESTS",
            header = listOf(
                "id", "name", "category", "defaultPricePaise", "level", "department", "isActive", "createdAt", "updatedAt"
            ),
            rows = tests.map {
                listOf(
                    it.id, it.name, it.category, it.defaultPricePaise.toString(),
                    it.level.name, it.department.name, it.isActive.toString(), it.createdAt.toString(), it.updatedAt.toString()
                )
            }
        )

        writeSection(
            name = "DOCTOR_TEST_RATES",
            header = listOf("id", "doctorId", "testId", "commissionType", "commissionValue", "updatedAt"),
            rows = rates.map {
                listOf(
                    it.id, it.doctorId, it.testId, it.commissionType.name,
                    it.commissionValue.toString(), it.updatedAt.toString()
                )
            }
        )

        writeSection(
            name = "ENTRIES",
            header = listOf(
                "id", "entryDate", "serialNo", "patientName", "patientAge", "patientGender",
                "patientMobile", "doctorId", "doctorNameSnapshot", "totalOriginalPricePaise",
                "discountPaise", "finalCollectedPaise", "totalCommissionPaise",
                "manualOverrideType", "manualOverrideValue", "notes", "createdAt", "updatedAt"
            ),
            rows = entries.map {
                listOf(
                    it.id, it.entryDate, it.serialNo.toString(), it.patientName,
                    it.patientAge?.toString() ?: "", it.patientGender.name, it.patientMobile,
                    it.doctorId ?: "", it.doctorNameSnapshot, it.totalOriginalPricePaise.toString(),
                    it.discountPaise.toString(), it.finalCollectedPaise.toString(),
                    it.totalCommissionPaise.toString(), it.manualOverrideType.name,
                    it.manualOverrideValue.toString(), it.notes,
                    it.createdAt.toString(), it.updatedAt.toString()
                )
            }
        )

        writeSection(
            name = "ENTRY_TESTS",
            header = listOf(
                "id", "entryId", "testId", "testNameSnapshot", "categorySnapshot",
                "levelSnapshot", "departmentSnapshot", "catalogPricePaise", "entryPricePaise", "updatedAt"
            ),
            rows = entryTests.map {
                listOf(
                    it.id, it.entryId, it.testId ?: "", it.testNameSnapshot, it.categorySnapshot,
                    it.levelSnapshot.name, it.departmentSnapshot.name, it.catalogPricePaise.toString(),
                    it.entryPricePaise.toString(), it.updatedAt.toString()
                )
            }
        )

        writeSection(
            name = "ENTRY_COMMISSIONS",
            header = listOf(
                "id", "entryId", "entryTestId", "doctorId", "sourceRule",
                "rateType", "rateValue", "basePricePaise", "commissionPaise", "updatedAt", "commissionSource"
            ),
            rows = entryCommissions.map {
                listOf(
                    it.id, it.entryId, it.entryTestId, it.doctorId ?: "", it.sourceRule.name,
                    it.rateType.name, it.rateValue.toString(), it.basePricePaise.toString(),
                    it.commissionPaise.toString(), it.updatedAt.toString(), it.commissionSource.name
                )
            }
        )

        writeSection(
            name = "PAYMENTS",
            header = listOf(
                "id", "doctorId", "paymentDate", "amountPaise", "method",
                "reference", "notes", "isReversal", "reversedPaymentId",
                "entryId", "source", "createdAt", "updatedAt"
            ),
            rows = payments.map {
                listOf(
                    it.id, it.doctorId, it.paymentDate, it.amountPaise.toString(), it.method.name,
                    it.reference, it.notes, it.isReversal.toString(),
                    it.reversedPaymentId ?: "", it.entryId ?: "", it.source.name,
                    it.createdAt.toString(), it.updatedAt.toString()
                )
            }
        )

        writeSection(
            name = "LOCKED_MONTHS",
            header = listOf("id", "monthKey", "lockedAt", "updatedAt"),
            rows = lockedMonths.map {
                listOf(it.id, it.monthKey, it.lockedAt.toString(), it.updatedAt.toString())
            }
        )

        writeSection(
            name = "SERIAL_COUNTERS",
            header = listOf("id", "entryDate", "highestSerial", "updatedAt"),
            rows = serialCounters.map {
                listOf(it.id, it.entryDate, it.highestSerial.toString(), it.updatedAt.toString())
            }
        )

        writeSection(
            name = "AUDIT_LOGS",
            header = listOf("id", "action", "entityType", "entityId", "summary", "snapshotJson", "createdAt", "updatedAt"),
            rows = auditLogs.map {
                listOf(
                    it.id, it.action.name, it.entityType, it.entityId,
                    it.summary, it.snapshotJson, it.createdAt.toString(), it.updatedAt.toString()
                )
            }
        )

        return sb.toString()
    }

    fun parseAndValidate(csvContent: String): Pair<BackupPreviewCounts, ParsedBackupPayload> =
        parseAndValidateInternal(csvContent)

    suspend fun restoreBackup(
        payload: ParsedBackupPayload,
        mode: RestoreMode,
        writeSafetyBackup: suspend (String) -> Unit
    ) {
        repository.beginRestore()
        var succeeded = false
        try {
            repository.restoreAndSeedMutex.withLock {
                val currentCsv = exportToCsv()
                writeSafetyBackup(currentCsv)

                db.withTransaction {
                    when (mode) {
                        RestoreMode.REPLACE_ALL -> {
                            db.patientEntryDao().deleteAllEntryCommissions()
                            db.patientEntryDao().deleteAllEntryTests()
                            db.patientEntryDao().deleteAllEntries()
                            db.paymentDao().deleteAll()
                            db.doctorTestRateDao().deleteAll()
                            db.testCatalogDao().deleteAll()
                            db.doctorDao().deleteAll()
                            db.lockedMonthDao().deleteAll()
                            db.serialCounterDao().deleteAll()
                            db.auditLogDao().deleteAll()
                            db.commissionSettingsDao().deleteAll()

                            payload.settings?.let { db.commissionSettingsDao().upsert(it) }

                            // Deduplicate doctors by id OR natural key (name + clinic) and build docIdMap
                            val docIdMap = HashMap<String, String>(payload.doctors.size)
                            val keptDoctors = mutableListOf<DoctorEntity>()
                            val docIdxById = HashMap<String, Int>()
                            val docIdxByKey = HashMap<String, Int>()
                            payload.doctors.forEach { doc ->
                                val key = StandardDoctors.doctorKey(doc.name, doc.clinic)
                                val existingIdx = docIdxById[doc.id] ?: docIdxByKey[key]
                                if (existingIdx != null) {
                                    val kept = keptDoctors[existingIdx]
                                    docIdMap[doc.id] = kept.id
                                    if (doc.id != kept.id && doc.openingBalancePaise != 0L) {
                                        keptDoctors[existingIdx] = kept.copy(
                                            openingBalancePaise = kept.openingBalancePaise + doc.openingBalancePaise
                                        )
                                    }
                                } else {
                                    val idx = keptDoctors.size
                                    keptDoctors.add(doc)
                                    docIdxById[doc.id] = idx
                                    docIdxByKey[key] = idx
                                    docIdMap[doc.id] = doc.id
                                }
                            }
                            if (keptDoctors.isNotEmpty()) db.doctorDao().upsertAll(keptDoctors)
                            val keptDoctorIdSet = keptDoctors.mapTo(HashSet()) { it.id }

                            // Deduplicate tests by id OR natural key (department + name) and build testIdMap
                            val testIdMap = HashMap<String, String>(payload.tests.size)
                            val keptTests = mutableListOf<TestCatalogEntity>()
                            val testIdSeen = HashSet<String>()
                            val testIdByKey = HashMap<String, String>()
                            payload.tests.forEach { test ->
                                val key = StandardTests.testKey(test.department, test.name)
                                val existingId = if (testIdSeen.contains(test.id)) test.id else testIdByKey[key]
                                if (existingId != null) {
                                    testIdMap[test.id] = existingId
                                } else {
                                    keptTests.add(test)
                                    testIdSeen.add(test.id)
                                    testIdByKey[key] = test.id
                                    testIdMap[test.id] = test.id
                                }
                            }
                            if (keptTests.isNotEmpty()) db.testCatalogDao().upsertAll(keptTests)
                            val keptTestIdSet = keptTests.mapTo(HashSet()) { it.id }

                            // Deduplicate and repoint doctor_test_rates
                            val seenRateIds = HashSet<String>()
                            val seenRatePairs = HashSet<String>()
                            val keptRates = payload.doctorTestRates.mapNotNull { r ->
                                val targetDocId = docIdMap[r.doctorId] ?: r.doctorId
                                val targetTestId = testIdMap[r.testId] ?: r.testId
                                if (!keptDoctorIdSet.contains(targetDocId) || !keptTestIdSet.contains(targetTestId)) {
                                    null
                                } else if (!seenRateIds.add(r.id) || !seenRatePairs.add("$targetDocId|$targetTestId")) {
                                    null
                                } else {
                                    r.copy(doctorId = targetDocId, testId = targetTestId)
                                }
                            }
                            if (keptRates.isNotEmpty()) db.doctorTestRateDao().upsertAll(keptRates)

                            // Deduplicate and repoint entries
                            val seenEntryIds = HashSet<String>()
                            val keptEntries = payload.entries.mapNotNull { entry ->
                                if (!seenEntryIds.add(entry.id)) {
                                    null
                                } else {
                                    entry.copy(doctorId = entry.doctorId?.let { docIdMap[it] ?: it })
                                }
                            }
                            if (keptEntries.isNotEmpty()) db.patientEntryDao().insertEntries(keptEntries)

                            // Repoint entry_tests
                            val seenEntryTestIds = HashSet<String>()
                            val keptEntryTests = payload.entryTests.mapNotNull { et ->
                                if (!seenEntryIds.contains(et.entryId) || !seenEntryTestIds.add(et.id)) {
                                    null
                                } else {
                                    et.copy(testId = et.testId?.let { testIdMap[it] ?: it })
                                }
                            }
                            if (keptEntryTests.isNotEmpty()) db.patientEntryDao().insertEntryTests(keptEntryTests)

                            // Repoint entry_commissions
                            val seenEntryCommIds = HashSet<String>()
                            val keptEntryComms = payload.entryCommissions.mapNotNull { ec ->
                                if (!seenEntryIds.contains(ec.entryId) || !seenEntryCommIds.add(ec.id)) {
                                    null
                                } else {
                                    ec.copy(doctorId = ec.doctorId?.let { docIdMap[it] ?: it })
                                }
                            }
                            if (keptEntryComms.isNotEmpty()) db.patientEntryDao().insertEntryCommissions(keptEntryComms)

                            // Deduplicate and repoint payments
                            val seenPaymentIds = HashSet<String>()
                            val keptPayments = payload.payments.mapNotNull { p ->
                                val targetDocId = docIdMap[p.doctorId] ?: p.doctorId
                                if (!keptDoctorIdSet.contains(targetDocId) || !seenPaymentIds.add(p.id)) {
                                    null
                                } else {
                                    p.copy(doctorId = targetDocId)
                                }
                            }
                            if (keptPayments.isNotEmpty()) db.paymentDao().upsertAll(keptPayments)

                            val seenMonthIds = HashSet<String>()
                            val seenMonthKeys = HashSet<String>()
                            val keptMonths = payload.lockedMonths.filter {
                                seenMonthIds.add(it.id) && seenMonthKeys.add(it.monthKey)
                            }
                            if (keptMonths.isNotEmpty()) db.lockedMonthDao().insertAll(keptMonths)

                            val seenCounterDates = HashSet<String>()
                            val keptCounters = payload.serialCounters.filter { seenCounterDates.add(it.entryDate) }
                            if (keptCounters.isNotEmpty()) db.serialCounterDao().upsertAll(keptCounters)

                            val seenAuditIds = HashSet<String>()
                            val keptAudits = payload.auditLogs.filter { seenAuditIds.add(it.id) }
                            if (keptAudits.isNotEmpty()) db.auditLogDao().insertAll(keptAudits)
                        }

                        RestoreMode.MERGE_SKIP_DUPLICATES -> {
                            val existingDoctors = db.doctorDao().getAll()
                            val existingDocById = existingDoctors.associateBy { it.id }.toMutableMap()
                            val existingDocByKey = existingDoctors.associateBy {
                                StandardDoctors.doctorKey(it.name, it.clinic)
                            }.toMutableMap()

                            val existingTests = db.testCatalogDao().getAll()
                            val existingTestById = existingTests.associateBy { it.id }.toMutableMap()
                            val existingTestByKey = existingTests.associateBy {
                                StandardTests.testKey(it.department, it.name)
                            }.toMutableMap()

                            val existingRates = db.doctorTestRateDao().getAll()
                            val existingRateKeys = existingRates.map { "${it.doctorId}|${it.testId}" }.toHashSet()
                            val existingRateIds = existingRates.map { it.id }.toHashSet()
                            val existingEntries = db.patientEntryDao().getAllEntries()
                            val existingEntryIds = existingEntries.map { it.id }.toHashSet()
                            val existingEntryTestsIds = db.patientEntryDao().getAllEntryTests().map { it.id }.toHashSet()
                            val existingEntryCommIds = db.patientEntryDao().getAllEntryCommissions().map { it.id }.toHashSet()
                            val existingPaymentIds = db.paymentDao().getAll().map { it.id }.toHashSet()
                            val existingMonths = db.lockedMonthDao().getAll()
                            val existingMonthKeys = existingMonths.map { it.monthKey }.toHashSet()
                            val existingMonthIds = existingMonths.map { it.id }.toHashSet()
                            val existingCounterDates = db.serialCounterDao().getAll().map { it.entryDate }.toHashSet()
                            val existingAuditIds = db.auditLogDao().getAll().map { it.id }.toHashSet()

                            if (db.commissionSettingsDao().getDefault() == null && payload.settings != null) {
                                db.commissionSettingsDao().upsert(payload.settings)
                            }

                            // Match doctors by id OR (name + clinic) and map backupId -> existingOrKeptId
                            val docIdMap = HashMap<String, String>(payload.doctors.size)
                            val newDoctors = mutableListOf<DoctorEntity>()
                            payload.doctors.forEach { doc ->
                                val key = StandardDoctors.doctorKey(doc.name, doc.clinic)
                                val match = existingDocById[doc.id] ?: existingDocByKey[key]
                                if (match != null) {
                                    docIdMap[doc.id] = match.id
                                } else {
                                    newDoctors.add(doc)
                                    existingDocById[doc.id] = doc
                                    existingDocByKey[key] = doc
                                    docIdMap[doc.id] = doc.id
                                }
                            }
                            if (newDoctors.isNotEmpty()) db.doctorDao().upsertAll(newDoctors)

                            // Match tests by id OR (department + name) and map backupId -> existingOrKeptId
                            val testIdMap = HashMap<String, String>(payload.tests.size)
                            val newTests = mutableListOf<TestCatalogEntity>()
                            payload.tests.forEach { test ->
                                val key = StandardTests.testKey(test.department, test.name)
                                val match = existingTestById[test.id] ?: existingTestByKey[key]
                                if (match != null) {
                                    testIdMap[test.id] = match.id
                                } else {
                                    newTests.add(test)
                                    existingTestById[test.id] = test
                                    existingTestByKey[key] = test
                                    testIdMap[test.id] = test.id
                                }
                            }
                            if (newTests.isNotEmpty()) db.testCatalogDao().upsertAll(newTests)

                            // Repoint and deduplicate doctor_test_rates
                            val newRates = payload.doctorTestRates.mapNotNull { rate ->
                                val targetDocId = docIdMap[rate.doctorId] ?: rate.doctorId
                                val targetTestId = testIdMap[rate.testId] ?: rate.testId
                                if (!existingDocById.containsKey(targetDocId) || !existingTestById.containsKey(targetTestId)) {
                                    null
                                } else if (existingRateIds.contains(rate.id) || !existingRateKeys.add("$targetDocId|$targetTestId")) {
                                    null
                                } else {
                                    existingRateIds.add(rate.id)
                                    rate.copy(doctorId = targetDocId, testId = targetTestId)
                                }
                            }
                            if (newRates.isNotEmpty()) db.doctorTestRateDao().upsertAll(newRates)

                            val usedSerialsByDate = existingEntries
                                .groupBy { it.entryDate }
                                .mapValues { (_, list) -> list.map { it.serialNo }.toMutableSet() }
                                .toMutableMap()

                            val newEntries = mutableListOf<PatientEntryEntity>()
                            val acceptedEntryIds = HashSet<String>()
                            payload.entries.forEach { entry ->
                                if (existingEntryIds.add(entry.id)) {
                                    val usedForDate = usedSerialsByDate.getOrPut(entry.entryDate) { mutableSetOf() }
                                    val resolvedSerial = if (entry.serialNo > 0 && !usedForDate.contains(entry.serialNo)) {
                                        entry.serialNo
                                    } else {
                                        com.example.domain.SerialManager.nextAvailableSerial(usedForDate)
                                    }
                                    usedForDate.add(resolvedSerial)
                                    newEntries.add(
                                        entry.copy(
                                            serialNo = resolvedSerial,
                                            doctorId = entry.doctorId?.let { docIdMap[it] ?: it }
                                        )
                                    )
                                    acceptedEntryIds.add(entry.id)
                                }
                            }
                            if (newEntries.isNotEmpty()) db.patientEntryDao().insertEntries(newEntries)

                            val newEntryTests = payload.entryTests.mapNotNull { et ->
                                if (acceptedEntryIds.contains(et.entryId) && existingEntryTestsIds.add(et.id)) {
                                    et.copy(testId = et.testId?.let { testIdMap[it] ?: it })
                                } else {
                                    null
                                }
                            }
                            if (newEntryTests.isNotEmpty()) db.patientEntryDao().insertEntryTests(newEntryTests)

                            val newEntryComms = payload.entryCommissions.mapNotNull { ec ->
                                if (acceptedEntryIds.contains(ec.entryId) && existingEntryCommIds.add(ec.id)) {
                                    ec.copy(doctorId = ec.doctorId?.let { docIdMap[it] ?: it })
                                } else {
                                    null
                                }
                            }
                            if (newEntryComms.isNotEmpty()) db.patientEntryDao().insertEntryCommissions(newEntryComms)

                            val newPayments = payload.payments.mapNotNull { p ->
                                val targetDocId = docIdMap[p.doctorId] ?: p.doctorId
                                if (existingDocById.containsKey(targetDocId) && existingPaymentIds.add(p.id)) {
                                    p.copy(doctorId = targetDocId)
                                } else {
                                    null
                                }
                            }
                            if (newPayments.isNotEmpty()) db.paymentDao().upsertAll(newPayments)

                            val newMonths = payload.lockedMonths.filter {
                                existingMonthIds.add(it.id) && existingMonthKeys.add(it.monthKey)
                            }
                            if (newMonths.isNotEmpty()) db.lockedMonthDao().insertAll(newMonths)

                            val newCounters = payload.serialCounters.filter { existingCounterDates.add(it.entryDate) }
                            if (newCounters.isNotEmpty()) db.serialCounterDao().upsertAll(newCounters)

                            val newAudits = payload.auditLogs.filter { existingAuditIds.add(it.id) }
                            if (newAudits.isNotEmpty()) db.auditLogDao().insertAll(newAudits)
                        }
                    }

                    repository.recheckSerialsAfterRestore()

                    db.auditLogDao().insert(
                        AuditLogEntity(
                            action = AuditAction.BACKUP_RESTORE,
                            entityType = "BACKUP",
                            entityId = "restore_${System.currentTimeMillis()}",
                            summary = "Restored CSV backup (${mode.name}): ${payload.entries.size} entries, ${payload.doctors.size} doctors, ${payload.payments.size} payments",
                            snapshotJson = JSONObject().apply {
                                put("mode", mode.name)
                                put("doctors", payload.doctors.size)
                                put("tests", payload.tests.size)
                                put("entries", payload.entries.size)
                                put("payments", payload.payments.size)
                            }.toString()
                        )
                    )
                }
                succeeded = true
            }
        } finally {
            repository.endRestore(succeeded)
        }
    }
}
