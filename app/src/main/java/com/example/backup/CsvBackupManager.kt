package com.example.backup

import androidx.room.withTransaction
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
import com.example.domain.DoctorCommissionReport
import com.example.domain.MoneyUtils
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

        fun exportDoctorCommissionCsv(report: DoctorCommissionReport): String {
            val sb = StringBuilder()
            sb.append('\uFEFF')
            sb.appendLine(encodeRow(listOf("MEDICO ULTRASOUND — DOCTOR COMMISSION STATEMENT")))
            sb.appendLine(encodeRow(listOf("Doctor", report.doctor.name, "Clinic", report.doctor.clinic, "Phone", report.doctor.phone)))
            sb.appendLine(encodeRow(listOf("Period", "${report.fromDate} to ${report.toDate}", "Department", report.departmentFilter.name)))
            sb.appendLine(
                encodeRow(
                    listOf(
                        "Total Patients", report.totalPatients.toString(),
                        "Total Tests", report.totalTests.toString(),
                        "Total Billed", MoneyUtils.formatPaise(report.totalBilledPaise, false),
                        "Total Commission", MoneyUtils.formatPaise(report.totalCommissionPaise, false),
                        "Paid (Range)", MoneyUtils.formatPaise(report.paidInRangePaise, false),
                        "Pending (Range)", MoneyUtils.formatPaise(report.rangePendingPaise, false),
                        "Pending (Overall)", MoneyUtils.formatPaise(report.overallPendingPaise, false)
                    )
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
            return sb.toString()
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

            val (settingsHeader, settingsRows) = rowsWithAllowedCols("SETTINGS", 5, 6, 7, 9)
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
                    else -> CommissionSettingsEntity(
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

            val entryCommissions = rowsFor("ENTRY_COMMISSIONS", 10).map { r ->
                EntryCommissionEntity(
                    id = r[0].ifBlank { throw CsvValidationException("EntryCommission id cannot be blank") },
                    entryId = r[1],
                    entryTestId = r[2],
                    doctorId = r[3].takeIf { it.isNotBlank() },
                    sourceRule = parseEnum<CommissionRuleSource>(r[4], "sourceRule"),
                    rateType = parseEnum<CommissionRateType>(r[5], "rateType"),
                    rateValue = parseLong(r[6], "rateValue"),
                    basePricePaise = parseLong(r[7], "basePricePaise"),
                    commissionPaise = parseLong(r[8], "commissionPaise"),
                    updatedAt = parseLong(r[9], "entryCommission.updatedAt")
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

    suspend fun exportToCsv(): String {
        val settings = repository.getSettings()
        val doctors = db.doctorDao().getAll()
        val tests = db.testCatalogDao().getAll()
        val rates = db.doctorTestRateDao().getAll()
        val entries = db.patientEntryDao().getAllEntries()
        val entryTests = db.patientEntryDao().getAllEntryTests()
        val entryCommissions = db.patientEntryDao().getAllEntryCommissions()
        val payments = db.paymentDao().getAll()
        val lockedMonths = db.lockedMonthDao().getAll()
        val serialCounters = db.serialCounterDao().getAll()
        val auditLogs = db.auditLogDao().getAll()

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
                "pathologyPercentBps", "xrayPercentBps", "autoPayOnEntrySave", "autoPayMethod", "updatedAt"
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
                    settings.updatedAt.toString()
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
                "rateType", "rateValue", "basePricePaise", "commissionPaise", "updatedAt"
            ),
            rows = entryCommissions.map {
                listOf(
                    it.id, it.entryId, it.entryTestId, it.doctorId ?: "", it.sourceRule.name,
                    it.rateType.name, it.rateValue.toString(), it.basePricePaise.toString(),
                    it.commissionPaise.toString(), it.updatedAt.toString()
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
                    if (payload.doctors.isNotEmpty()) db.doctorDao().upsertAll(payload.doctors)
                    if (payload.tests.isNotEmpty()) db.testCatalogDao().upsertAll(payload.tests)
                    if (payload.doctorTestRates.isNotEmpty()) db.doctorTestRateDao().upsertAll(payload.doctorTestRates)
                    if (payload.entries.isNotEmpty()) db.patientEntryDao().insertEntries(payload.entries)
                    if (payload.entryTests.isNotEmpty()) db.patientEntryDao().insertEntryTests(payload.entryTests)
                    if (payload.entryCommissions.isNotEmpty()) db.patientEntryDao().insertEntryCommissions(payload.entryCommissions)
                    if (payload.payments.isNotEmpty()) db.paymentDao().upsertAll(payload.payments)
                    if (payload.lockedMonths.isNotEmpty()) db.lockedMonthDao().insertAll(payload.lockedMonths)
                    if (payload.serialCounters.isNotEmpty()) db.serialCounterDao().upsertAll(payload.serialCounters)
                    if (payload.auditLogs.isNotEmpty()) db.auditLogDao().insertAll(payload.auditLogs)
                }

                RestoreMode.MERGE_SKIP_DUPLICATES -> {
                    val existingDoctorIds = db.doctorDao().getAll().map { it.id }.toHashSet()
                    val existingTestIds = db.testCatalogDao().getAll().map { it.id }.toHashSet()
                    val existingRateKeys = db.doctorTestRateDao().getAll().map { "${it.doctorId}|${it.testId}" }.toHashSet()
                    val existingRateIds = db.doctorTestRateDao().getAll().map { it.id }.toHashSet()
                    val existingEntries = db.patientEntryDao().getAllEntries()
                    val existingEntryIds = existingEntries.map { it.id }.toHashSet()
                    val existingEntryTestsIds = db.patientEntryDao().getAllEntryTests().map { it.id }.toHashSet()
                    val existingEntryCommIds = db.patientEntryDao().getAllEntryCommissions().map { it.id }.toHashSet()
                    val existingPaymentIds = db.paymentDao().getAll().map { it.id }.toHashSet()
                    val existingMonthKeys = db.lockedMonthDao().getAll().map { it.monthKey }.toHashSet()
                    val existingMonthIds = db.lockedMonthDao().getAll().map { it.id }.toHashSet()
                    val existingCounterDates = db.serialCounterDao().getAll().map { it.entryDate }.toHashSet()
                    val existingAuditIds = db.auditLogDao().getAll().map { it.id }.toHashSet()

                    if (db.commissionSettingsDao().getDefault() == null && payload.settings != null) {
                        db.commissionSettingsDao().upsert(payload.settings)
                    }

                    val newDoctors = payload.doctors.filter { !existingDoctorIds.contains(it.id) }
                    if (newDoctors.isNotEmpty()) db.doctorDao().upsertAll(newDoctors)

                    val newTests = payload.tests.filter { !existingTestIds.contains(it.id) }
                    if (newTests.isNotEmpty()) db.testCatalogDao().upsertAll(newTests)

                    val newRates = payload.doctorTestRates.filter {
                        !existingRateIds.contains(it.id) && !existingRateKeys.contains("${it.doctorId}|${it.testId}")
                    }
                    if (newRates.isNotEmpty()) db.doctorTestRateDao().upsertAll(newRates)

                    val usedSerialsByDate = existingEntries
                        .groupBy { it.entryDate }
                        .mapValues { (_, list) -> list.map { it.serialNo }.toMutableSet() }
                        .toMutableMap()

                    val newEntries = mutableListOf<PatientEntryEntity>()
                    val acceptedEntryIds = HashSet<String>()
                    payload.entries.forEach { entry ->
                        if (!existingEntryIds.contains(entry.id)) {
                            val usedForDate = usedSerialsByDate.getOrPut(entry.entryDate) { mutableSetOf() }
                            val resolvedSerial = if (entry.serialNo > 0 && !usedForDate.contains(entry.serialNo)) {
                                entry.serialNo
                            } else {
                                com.example.domain.SerialManager.nextAvailableSerial(usedForDate)
                            }
                            usedForDate.add(resolvedSerial)
                            newEntries.add(entry.copy(serialNo = resolvedSerial))
                            acceptedEntryIds.add(entry.id)
                        }
                    }
                    if (newEntries.isNotEmpty()) db.patientEntryDao().insertEntries(newEntries)

                    val newEntryTests = payload.entryTests.filter {
                        acceptedEntryIds.contains(it.entryId) && !existingEntryTestsIds.contains(it.id)
                    }
                    if (newEntryTests.isNotEmpty()) db.patientEntryDao().insertEntryTests(newEntryTests)

                    val newEntryComms = payload.entryCommissions.filter {
                        acceptedEntryIds.contains(it.entryId) && !existingEntryCommIds.contains(it.id)
                    }
                    if (newEntryComms.isNotEmpty()) db.patientEntryDao().insertEntryCommissions(newEntryComms)

                    val newPayments = payload.payments.filter { !existingPaymentIds.contains(it.id) }
                    if (newPayments.isNotEmpty()) db.paymentDao().upsertAll(newPayments)

                    val newMonths = payload.lockedMonths.filter {
                        !existingMonthIds.contains(it.id) && !existingMonthKeys.contains(it.monthKey)
                    }
                    if (newMonths.isNotEmpty()) db.lockedMonthDao().insertAll(newMonths)

                    val newCounters = payload.serialCounters.filter { !existingCounterDates.contains(it.entryDate) }
                    if (newCounters.isNotEmpty()) db.serialCounterDao().upsertAll(newCounters)

                    val newAudits = payload.auditLogs.filter { !existingAuditIds.contains(it.id) }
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
    }
}
