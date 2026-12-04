package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.catalog.BulkDoctorLoadResult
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
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.SerialCounterEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.domain.SerialManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class DoctorDebugSnapshot(
    val rawCount: Int,
    val activeCount: Int,
    val first15: List<DoctorEntity>
)

data class DuplicateDoctorGroup(
    val key: String,
    val displayName: String,
    val clinic: String,
    val kept: DoctorEntity,
    val duplicates: List<DoctorEntity>
)

data class DuplicateTestGroup(
    val key: String,
    val displayName: String,
    val department: TestDepartment,
    val kept: TestCatalogEntity,
    val duplicates: List<TestCatalogEntity>
)

data class DuplicateScanPreview(
    val doctorGroups: List<DuplicateDoctorGroup>,
    val testGroups: List<DuplicateTestGroup>
) {
    val extraDoctorCount: Int get() = doctorGroups.sumOf { it.duplicates.size }
    val extraTestCount: Int get() = testGroups.sumOf { it.duplicates.size }
    val hasDuplicates: Boolean get() = extraDoctorCount > 0 || extraTestCount > 0
}

data class DuplicateCleanupResult(
    val mergedDoctorsCount: Int,
    val mergedTestsCount: Int
)

data class DoctorBalanceSummary(
    val doctor: DoctorEntity,
    val totalBilledPaise: Long,
    val totalCommissionPaise: Long,
    val netPaidPaise: Long,
    val pendingPaise: Long,
    val entryCount: Int
)

data class EntrySaveRequest(
    val existingEntryId: String? = null,
    val entryDate: String,
    val patientName: String,
    val patientAge: Int?,
    val patientGender: Gender,
    val patientMobile: String,
    val doctorId: String?, // null = Self
    val tests: List<EntryTestDraft>,
    val discountPaise: Long,
    val manualOverrideType: CommissionRateType,
    val manualOverrideValue: Long,
    val notes: String = "",
    val payCommissionNow: Boolean? = null,
    val autoPayMethod: PaymentMethod? = null
)

data class EntrySaveResult(
    val details: PatientEntryWithDetails,
    val autoPaidPaise: Long = 0L,
    val autoPayment: PaymentEntity? = null
)

data class EntryTestDraft(
    val draftId: String = UUID.randomUUID().toString(),
    val testId: String?,
    val testName: String,
    val category: String,
    val level: TestLevel,
    val department: TestDepartment = TestDepartment.USG,
    val catalogPricePaise: Long,
    val entryPricePaise: Long,
    val manualCommissionType: CommissionRateType = CommissionRateType.NONE,
    val manualCommissionValue: Long = 0L
)

data class EntryMergeRequest(
    val targetEntryId: String,
    val addedTests: List<EntryTestDraft>,
    val incomingGender: Gender? = null,
    val incomingMobile: String = "",
    val payCommissionNow: Boolean? = null,
    val autoPayMethod: PaymentMethod? = null
)

data class EntryMergeResult(
    val details: PatientEntryWithDetails,
    val addedTestsCount: Int,
    val addedTotalPaise: Long,
    val addedCommissionPaise: Long,
    val autoPaidPaise: Long = 0L,
    val autoPayment: PaymentEntity? = null
)

data class ScanBatchSaveRequest(
    val newEntries: List<EntrySaveRequest>,
    val mergeEntries: List<EntryMergeRequest>
)

data class ScanBatchSaveResult(
    val savedResults: List<EntrySaveResult>,
    val mergedResults: List<EntryMergeResult>
) {
    val newCount: Int get() = savedResults.size
    val mergedCount: Int get() = mergedResults.size
}

class MonthLockedException(val monthKey: String) :
    IllegalStateException("Month $monthKey is locked and cannot be modified.")

class OverpaymentException(val pendingPaise: Long, val attemptedPaise: Long) :
    IllegalArgumentException("Payment ${MoneyUtils.formatPaise(attemptedPaise)} exceeds pending ${MoneyUtils.formatPaise(pendingPaise)}.")

class LabRepository(private val db: AppDatabase) {
    private val doctorDao = db.doctorDao()
    private val testDao = db.testCatalogDao()
    private val rateDao = db.doctorTestRateDao()
    private val entryDao = db.patientEntryDao()
    private val paymentDao = db.paymentDao()
    private val lockedMonthDao = db.lockedMonthDao()
    private val serialCounterDao = db.serialCounterDao()
    private val auditDao = db.auditLogDao()
    private val settingsDao = db.commissionSettingsDao()

    val restoreAndSeedMutex = Mutex()

    @Volatile
    var isRestoreInProgress: Boolean = false
        private set

    @Volatile
    var hasCompletedRestore: Boolean = false
        private set

    fun beginRestore() {
        isRestoreInProgress = true
    }

    fun endRestore(succeeded: Boolean) {
        if (succeeded) {
            hasCompletedRestore = true
        }
        isRestoreInProgress = false
    }

    val doctorsFlow: Flow<List<DoctorEntity>> = doctorDao.observeAll()
    val activeDoctorsFlow: Flow<List<DoctorEntity>> = doctorDao.observeActive()
    val testsFlow: Flow<List<TestCatalogEntity>> = testDao.observeAll()
    val activeTestsFlow: Flow<List<TestCatalogEntity>> = testDao.observeActive()
    val doctorTestRatesFlow: Flow<List<DoctorTestRateEntity>> = rateDao.observeAll()
    val entriesFlow: Flow<List<PatientEntryWithDetails>> = entryDao.observeAllWithDetails()
    val paymentsFlow: Flow<List<PaymentEntity>> = paymentDao.observeAll()
    val lockedMonthsFlow: Flow<List<LockedMonthEntity>> = lockedMonthDao.observeAll()
    val auditLogsFlow: Flow<List<AuditLogEntity>> = auditDao.observeAll()

    val settingsFlow: Flow<CommissionSettingsEntity> = settingsDao.observeDefault()
        .map { it ?: CommissionSettingsEntity() }

    val doctorBalancesFlow: Flow<List<DoctorBalanceSummary>> = combine(
        doctorsFlow,
        entriesFlow,
        paymentsFlow
    ) { doctors, entries, payments ->
        val entriesByDoctor = entries.groupBy { it.entry.doctorId }
        val paymentsByDoctor = payments.groupBy { it.doctorId }
        doctors.map { doc ->
            val docEntries = entriesByDoctor[doc.id].orEmpty()
            val docPayments = paymentsByDoctor[doc.id].orEmpty()
            val totalBilled = docEntries.sumOf { it.entry.finalCollectedPaise }
            val totalCommission = docEntries.sumOf { it.entry.totalCommissionPaise }
            val netPaid = docPayments.sumOf { it.amountPaise }
            val pending = doc.openingBalancePaise + totalCommission - netPaid
            DoctorBalanceSummary(
                doctor = doc,
                totalBilledPaise = totalBilled,
                totalCommissionPaise = totalCommission,
                netPaidPaise = netPaid,
                pendingPaise = pending,
                entryCount = docEntries.size
            )
        }
    }

    suspend fun getSettings(): CommissionSettingsEntity {
        return settingsDao.getDefault() ?: CommissionSettingsEntity().also { settingsDao.upsert(it) }
    }

    suspend fun updateCommissionSettings(
        normalPercentBps: Int,
        level2PercentBps: Int,
        globalPercentBps: Int,
        pathologyPercentBps: Int = 3000,
        xrayPercentBps: Int = 3000,
        normalCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        normalFixedPaise: Long = 0L,
        level2CommissionType: CommissionRateType = CommissionRateType.PERCENT,
        level2FixedPaise: Long = 0L,
        globalCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        globalFixedPaise: Long = 0L,
        pathologyCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        pathologyFixedPaise: Long = 0L,
        xrayCommissionType: CommissionRateType = CommissionRateType.PERCENT,
        xrayFixedPaise: Long = 0L
    ) {
        val current = getSettings()
        fun sanitizeType(t: CommissionRateType): CommissionRateType =
            if (t == CommissionRateType.FIXED) CommissionRateType.FIXED else CommissionRateType.PERCENT

        val updated = CommissionSettingsEntity(
            id = "default",
            normalPercentBps = normalPercentBps.coerceIn(0, 10000),
            level2PercentBps = level2PercentBps.coerceIn(0, 10000),
            globalPercentBps = globalPercentBps.coerceIn(0, 10000),
            pathologyPercentBps = pathologyPercentBps.coerceIn(0, 10000),
            xrayPercentBps = xrayPercentBps.coerceIn(0, 10000),
            autoPayOnEntrySave = current.autoPayOnEntrySave,
            autoPayMethod = current.autoPayMethod,
            updatedAt = System.currentTimeMillis(),
            normalCommissionType = sanitizeType(normalCommissionType),
            normalFixedPaise = normalFixedPaise.coerceAtLeast(0L),
            level2CommissionType = sanitizeType(level2CommissionType),
            level2FixedPaise = level2FixedPaise.coerceAtLeast(0L),
            globalCommissionType = sanitizeType(globalCommissionType),
            globalFixedPaise = globalFixedPaise.coerceAtLeast(0L),
            pathologyCommissionType = sanitizeType(pathologyCommissionType),
            pathologyFixedPaise = pathologyFixedPaise.coerceAtLeast(0L),
            xrayCommissionType = sanitizeType(xrayCommissionType),
            xrayFixedPaise = xrayFixedPaise.coerceAtLeast(0L)
        )
        fun formatRate(type: CommissionRateType, bps: Int, fixed: Long): String =
            if (type == CommissionRateType.FIXED) MoneyUtils.formatPaise(fixed) else MoneyUtils.bpsToPercentString(bps)

        db.withTransaction {
            settingsDao.upsert(updated)
            if (current.normalPercentBps != updated.normalPercentBps ||
                current.level2PercentBps != updated.level2PercentBps ||
                current.globalPercentBps != updated.globalPercentBps ||
                current.pathologyPercentBps != updated.pathologyPercentBps ||
                current.xrayPercentBps != updated.xrayPercentBps ||
                current.normalCommissionType != updated.normalCommissionType ||
                current.normalFixedPaise != updated.normalFixedPaise ||
                current.level2CommissionType != updated.level2CommissionType ||
                current.level2FixedPaise != updated.level2FixedPaise ||
                current.globalCommissionType != updated.globalCommissionType ||
                current.globalFixedPaise != updated.globalFixedPaise ||
                current.pathologyCommissionType != updated.pathologyCommissionType ||
                current.pathologyFixedPaise != updated.pathologyFixedPaise ||
                current.xrayCommissionType != updated.xrayCommissionType ||
                current.xrayFixedPaise != updated.xrayFixedPaise
            ) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.RATE_CHANGE,
                        entityType = "SETTINGS",
                        entityId = "default",
                        summary = "Updated commission rates: USG Normal ${formatRate(updated.normalCommissionType, updated.normalPercentBps, updated.normalFixedPaise)}, USG L2 ${formatRate(updated.level2CommissionType, updated.level2PercentBps, updated.level2FixedPaise)}, Pathology ${formatRate(updated.pathologyCommissionType, updated.pathologyPercentBps, updated.pathologyFixedPaise)}, X-Ray ${formatRate(updated.xrayCommissionType, updated.xrayPercentBps, updated.xrayFixedPaise)}, Global ${formatRate(updated.globalCommissionType, updated.globalPercentBps, updated.globalFixedPaise)}",
                        snapshotJson = JSONObject().apply {
                            put("normalPercentBps", updated.normalPercentBps)
                            put("normalCommissionType", updated.normalCommissionType.name)
                            put("normalFixedPaise", updated.normalFixedPaise)
                            put("level2PercentBps", updated.level2PercentBps)
                            put("level2CommissionType", updated.level2CommissionType.name)
                            put("level2FixedPaise", updated.level2FixedPaise)
                            put("pathologyPercentBps", updated.pathologyPercentBps)
                            put("pathologyCommissionType", updated.pathologyCommissionType.name)
                            put("pathologyFixedPaise", updated.pathologyFixedPaise)
                            put("xrayPercentBps", updated.xrayPercentBps)
                            put("xrayCommissionType", updated.xrayCommissionType.name)
                            put("xrayFixedPaise", updated.xrayFixedPaise)
                            put("globalPercentBps", updated.globalPercentBps)
                            put("globalCommissionType", updated.globalCommissionType.name)
                            put("globalFixedPaise", updated.globalFixedPaise)
                        }.toString()
                    )
                )
            }
        }
    }

    suspend fun updateAutoPaySettings(enabled: Boolean, method: PaymentMethod) {
        val current = getSettings()
        val updated = current.copy(
            autoPayOnEntrySave = enabled,
            autoPayMethod = method,
            updatedAt = System.currentTimeMillis()
        )
        settingsDao.upsert(updated)
    }

    suspend fun previewNextSerial(entryDate: String): Int {
        val used = entryDao.getSerialsForDate(entryDate)
        return SerialManager.nextAvailableSerial(used)
    }

    suspend fun isMonthLocked(monthKey: String): Boolean {
        return lockedMonthDao.getByMonthKey(monthKey) != null
    }

    suspend fun savePatientEntry(request: EntrySaveRequest): PatientEntryWithDetails {
        return savePatientEntryWithResult(request).details
    }

    suspend fun savePatientEntryWithResult(request: EntrySaveRequest): EntrySaveResult {
        return db.withTransaction {
            saveSingleEntryInsideTx(request, System.currentTimeMillis())
        }
    }

    suspend fun savePatientEntriesAtomic(requests: List<EntrySaveRequest>): List<EntrySaveResult> {
        require(requests.isNotEmpty()) { "At least one entry is required" }
        return db.withTransaction {
            val now = System.currentTimeMillis()
            requests.map { request ->
                saveSingleEntryInsideTx(request, now)
            }
        }
    }

    suspend fun mergeTestsIntoExistingEntry(request: EntryMergeRequest): EntryMergeResult {
        return db.withTransaction {
            mergeIntoExistingInsideTx(request, System.currentTimeMillis())
        }
    }

    suspend fun saveAndMergeScannedEntriesAtomic(batch: ScanBatchSaveRequest): ScanBatchSaveResult {
        require(batch.newEntries.isNotEmpty() || batch.mergeEntries.isNotEmpty()) {
            "At least one new or merged entry is required"
        }
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val savedResults = batch.newEntries.map { request ->
                saveSingleEntryInsideTx(request, now)
            }
            val mergedResults = batch.mergeEntries.map { request ->
                mergeIntoExistingInsideTx(request, now)
            }
            ScanBatchSaveResult(
                savedResults = savedResults,
                mergedResults = mergedResults
            )
        }
    }

    private suspend fun mergeIntoExistingInsideTx(
        request: EntryMergeRequest,
        now: Long
    ): EntryMergeResult {
        require(request.addedTests.isNotEmpty()) { "At least one test is required to merge" }
        val existing = entryDao.getWithDetailsById(request.targetEntryId)
            ?: throw IllegalArgumentException("Target patient entry not found")
        val targetMonth = DateUtils.monthKeyOf(existing.entry.entryDate)
        if (lockedMonthDao.getByMonthKey(monthKey = targetMonth) != null) {
            throw MonthLockedException(targetMonth)
        }

        val doctor = existing.entry.doctorId?.let { doctorDao.getById(it) }
        if (doctor != null) {
            request.addedTests.forEach { draft ->
                when (CommissionEngine.validateLineManualCommission(
                    pricePaise = draft.entryPricePaise,
                    manualType = draft.manualCommissionType,
                    manualValue = draft.manualCommissionValue
                )) {
                    CommissionEngine.LineCommissionValidation.Negative ->
                        throw IllegalArgumentException("Commission for ${draft.testName} cannot be negative")
                    is CommissionEngine.LineCommissionValidation.ExceedsPrice ->
                        throw IllegalArgumentException("Commission for ${draft.testName} cannot exceed test price")
                    CommissionEngine.LineCommissionValidation.Valid -> Unit
                }
            }
        }

        val settings = getSettings()
        val ratesMap = if (doctor != null) {
            rateDao.getRatesForDoctor(doctor.id).associateBy { it.testId }
        } else {
            emptyMap()
        }
        val overrideType = if (existing.entry.manualOverrideType == CommissionRateType.FIXED) {
            CommissionRateType.NONE
        } else {
            existing.entry.manualOverrideType
        }
        val overrideVal = if (existing.entry.manualOverrideType == CommissionRateType.FIXED) {
            0L
        } else {
            existing.entry.manualOverrideValue
        }

        val addedEngineResult = CommissionEngine.calculateEntryCommissions(
            doctor = doctor,
            lines = request.addedTests.map {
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
            manualOverrideValue = overrideVal,
            doctorTestRates = ratesMap,
            settings = settings
        )

        val entryId = existing.entry.id
        val newTestEntities = request.addedTests.map { draft ->
            EntryTestEntity(
                id = UUID.randomUUID().toString(),
                entryId = entryId,
                testId = draft.testId,
                testNameSnapshot = draft.testName,
                categorySnapshot = draft.category,
                levelSnapshot = draft.level,
                departmentSnapshot = draft.department,
                catalogPricePaise = draft.catalogPricePaise,
                entryPricePaise = draft.entryPricePaise.coerceAtLeast(0L),
                updatedAt = now
            )
        }
        val resultByDraft = addedEngineResult.lineResults.associateBy { it.tempLineId }
        val newCommissionEntities = request.addedTests.mapIndexed { idx, draft ->
            val testEntity = newTestEntities[idx]
            val lineComm = resultByDraft[draft.draftId]!!
            EntryCommissionEntity(
                id = UUID.randomUUID().toString(),
                entryId = entryId,
                entryTestId = testEntity.id,
                doctorId = doctor?.id,
                sourceRule = lineComm.sourceRule,
                rateType = lineComm.rateType,
                rateValue = lineComm.rateValue,
                basePricePaise = lineComm.basePricePaise,
                commissionPaise = lineComm.commissionPaise,
                updatedAt = now,
                commissionSource = lineComm.commissionSource
            )
        }

        val updatedGender = if (
            existing.entry.patientGender == Gender.OTHER &&
            request.incomingGender != null &&
            request.incomingGender != Gender.OTHER
        ) {
            request.incomingGender
        } else {
            existing.entry.patientGender
        }
        val updatedMobile = if (existing.entry.patientMobile.isBlank() && request.incomingMobile.isNotBlank()) {
            request.incomingMobile.trim()
        } else {
            existing.entry.patientMobile
        }

        val newTotalOriginal = existing.entry.totalOriginalPricePaise + addedEngineResult.totalOriginalPricePaise
        val newFinalCollected = (newTotalOriginal - existing.entry.discountPaise).coerceAtLeast(0L)
        val newTotalCommission = existing.entry.totalCommissionPaise + addedEngineResult.totalCommissionPaise

        val updatedEntry = existing.entry.copy(
            patientGender = updatedGender,
            patientMobile = updatedMobile,
            totalOriginalPricePaise = newTotalOriginal,
            finalCollectedPaise = newFinalCollected,
            totalCommissionPaise = newTotalCommission,
            updatedAt = now
        )

        entryDao.updateEntry(updatedEntry)
        entryDao.insertEntryTests(newTestEntities)
        entryDao.insertEntryCommissions(newCommissionEntities)

        request.addedTests.forEach { draft ->
            val lineComm = resultByDraft[draft.draftId] ?: return@forEach
            if (lineComm.commissionSource == CommissionSource.MANUAL) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.MANUAL_COMMISSION,
                        entityType = "PATIENT_ENTRY",
                        entityId = entryId,
                        summary = "Manual commission for ${draft.testName} (#${existing.entry.serialNo} ${existing.entry.patientName}): Auto ${MoneyUtils.formatPaise(lineComm.autoCommissionPaise)} -> Manual ${MoneyUtils.formatPaise(lineComm.commissionPaise)}",
                        snapshotJson = JSONObject().apply {
                            put("entryId", entryId)
                            put("testName", draft.testName)
                            put("autoValue", lineComm.autoCommissionPaise)
                            put("manualValue", lineComm.commissionPaise)
                            put("rateType", lineComm.rateType.name)
                            put("rateValue", lineComm.rateValue)
                        }.toString()
                    )
                )
            }
        }

        val addedTestNamesArr = JSONArray().apply {
            newTestEntities.forEach { put(it.testNameSnapshot) }
        }
        auditDao.insert(
            AuditLogEntity(
                action = AuditAction.ENTRY_MERGE,
                entityType = "PATIENT_ENTRY",
                entityId = entryId,
                summary = "Merged ${newTestEntities.size} test(s) into Serial #${existing.entry.serialNo} (${existing.entry.entryDate}) - ${existing.entry.patientName} (+${MoneyUtils.formatPaise(addedEngineResult.totalOriginalPricePaise)})",
                snapshotJson = JSONObject().apply {
                    put("entryId", entryId)
                    put("serial", existing.entry.serialNo)
                    put("addedTestNames", addedTestNamesArr)
                    put("addedTotalPaise", addedEngineResult.totalOriginalPricePaise)
                    put("addedCommissionPaise", addedEngineResult.totalCommissionPaise)
                }.toString()
            )
        )

        val payMethod = request.autoPayMethod ?: settings.autoPayMethod
        var insertedAutoPayment: PaymentEntity? = null
        if (doctor != null &&
            addedEngineResult.totalCommissionPaise > 0L &&
            settings.autoPayOnEntrySave &&
            (request.payCommissionNow ?: true)
        ) {
            val newAuto = PaymentEntity(
                doctorId = doctor.id,
                paymentDate = existing.entry.entryDate,
                amountPaise = addedEngineResult.totalCommissionPaise,
                method = payMethod,
                reference = "AUTO #${existing.entry.serialNo} ${existing.entry.patientName} (added)",
                notes = "Auto-paid on merged tests (#${existing.entry.serialNo})",
                isReversal = false,
                reversedPaymentId = null,
                entryId = entryId,
                source = PaymentSource.AUTO,
                createdAt = now,
                updatedAt = now
            )
            paymentDao.insert(newAuto)
            insertedAutoPayment = newAuto
        }

        val refreshed = entryDao.getWithDetailsById(entryId)
            ?: PatientEntryWithDetails(
                entry = updatedEntry,
                tests = existing.tests + newTestEntities,
                commissions = existing.commissions + newCommissionEntities
            )

        return EntryMergeResult(
            details = refreshed,
            addedTestsCount = newTestEntities.size,
            addedTotalPaise = addedEngineResult.totalOriginalPricePaise,
            addedCommissionPaise = addedEngineResult.totalCommissionPaise,
            autoPaidPaise = insertedAutoPayment?.amountPaise ?: 0L,
            autoPayment = insertedAutoPayment
        )
    }

    private suspend fun saveSingleEntryInsideTx(
        request: EntrySaveRequest,
        now: Long
    ): EntrySaveResult {
        require(request.patientName.isNotBlank()) { "Patient name is required" }
        require(request.tests.isNotEmpty()) { "At least one test is required" }

        val targetMonth = DateUtils.monthKeyOf(request.entryDate)
        if (lockedMonthDao.getByMonthKey(targetMonth) != null) {
            throw MonthLockedException(targetMonth)
        }

        val existing = request.existingEntryId?.let { entryDao.getWithDetailsById(it) }
        if (existing != null) {
            val oldMonth = DateUtils.monthKeyOf(existing.entry.entryDate)
            if (lockedMonthDao.getByMonthKey(oldMonth) != null) {
                throw MonthLockedException(oldMonth)
            }
        }

        val doctor = request.doctorId?.let { doctorDao.getById(it) }
        if (doctor != null) {
            request.tests.forEach { draft ->
                when (CommissionEngine.validateLineManualCommission(
                    pricePaise = draft.entryPricePaise,
                    manualType = draft.manualCommissionType,
                    manualValue = draft.manualCommissionValue
                )) {
                    CommissionEngine.LineCommissionValidation.Negative ->
                        throw IllegalArgumentException("Commission for ${draft.testName} cannot be negative")
                    is CommissionEngine.LineCommissionValidation.ExceedsPrice ->
                        throw IllegalArgumentException("Commission for ${draft.testName} cannot exceed test price")
                    CommissionEngine.LineCommissionValidation.Valid -> Unit
                }
            }
        }
        val settings = getSettings()
        val ratesMap = if (doctor != null) {
            rateDao.getRatesForDoctor(doctor.id).associateBy { it.testId }
        } else {
            emptyMap()
        }

        val engineResult = CommissionEngine.calculateEntryCommissions(
            doctor = doctor,
            lines = request.tests.map {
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
            discountPaise = request.discountPaise,
            manualOverrideType = request.manualOverrideType,
            manualOverrideValue = request.manualOverrideValue,
            doctorTestRates = ratesMap,
            settings = settings
        )

        val entryId = existing?.entry?.id ?: UUID.randomUUID().toString()
        val serialNo = if (existing != null && existing.entry.entryDate == request.entryDate) {
            existing.entry.serialNo
        } else {
            val existingSerials = entryDao.getSerialsForDate(request.entryDate)
            SerialManager.nextAvailableSerial(existingSerials)
        }

        val entryEntity = PatientEntryEntity(
            id = entryId,
            entryDate = request.entryDate,
            serialNo = serialNo,
            patientName = request.patientName.trim(),
            patientAge = request.patientAge,
            patientGender = request.patientGender,
            patientMobile = request.patientMobile.trim(),
            doctorId = doctor?.id,
            doctorNameSnapshot = doctor?.name ?: "Self / No Doctor",
            totalOriginalPricePaise = engineResult.totalOriginalPricePaise,
            discountPaise = engineResult.discountPaise,
            finalCollectedPaise = engineResult.finalCollectedPaise,
            totalCommissionPaise = engineResult.totalCommissionPaise,
            manualOverrideType = request.manualOverrideType,
            manualOverrideValue = request.manualOverrideValue,
            notes = request.notes.trim(),
            createdAt = existing?.entry?.createdAt ?: now,
            updatedAt = now
        )

        val entryTestEntities = request.tests.map { draft ->
            EntryTestEntity(
                id = UUID.randomUUID().toString(),
                entryId = entryId,
                testId = draft.testId,
                testNameSnapshot = draft.testName,
                categorySnapshot = draft.category,
                levelSnapshot = draft.level,
                departmentSnapshot = draft.department,
                catalogPricePaise = draft.catalogPricePaise,
                entryPricePaise = draft.entryPricePaise.coerceAtLeast(0L),
                updatedAt = now
            )
        }

        val resultByDraft = engineResult.lineResults.associateBy { it.tempLineId }
        val commissionEntities = request.tests.mapIndexed { idx, draft ->
            val testEntity = entryTestEntities[idx]
            val lineComm = resultByDraft[draft.draftId]!!
            EntryCommissionEntity(
                id = UUID.randomUUID().toString(),
                entryId = entryId,
                entryTestId = testEntity.id,
                doctorId = doctor?.id,
                sourceRule = lineComm.sourceRule,
                rateType = lineComm.rateType,
                rateValue = lineComm.rateValue,
                basePricePaise = lineComm.basePricePaise,
                commissionPaise = lineComm.commissionPaise,
                updatedAt = now,
                commissionSource = lineComm.commissionSource
            )
        }

        if (existing != null) {
            entryDao.deleteEntryCommissionsForEntry(entryId)
            entryDao.deleteEntryTestsForEntry(entryId)
            entryDao.updateEntry(entryEntity)
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.ENTRY_EDIT,
                    entityType = "PATIENT_ENTRY",
                    entityId = entryId,
                    summary = "Edited Serial #${entryEntity.serialNo} (${entryEntity.entryDate}) - ${entryEntity.patientName}",
                    snapshotJson = buildEntrySnapshotJson(existing)
                )
            )
        } else {
            entryDao.insertEntry(entryEntity)
        }
        entryDao.insertEntryTests(entryTestEntities)
        entryDao.insertEntryCommissions(commissionEntities)

        request.tests.forEach { draft ->
            val lineComm = resultByDraft[draft.draftId] ?: return@forEach
            if (lineComm.commissionSource == CommissionSource.MANUAL) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.MANUAL_COMMISSION,
                        entityType = "PATIENT_ENTRY",
                        entityId = entryId,
                        summary = "Manual commission for ${draft.testName} (#${entryEntity.serialNo} ${entryEntity.patientName}): Auto ${MoneyUtils.formatPaise(lineComm.autoCommissionPaise)} -> Manual ${MoneyUtils.formatPaise(lineComm.commissionPaise)}",
                        snapshotJson = JSONObject().apply {
                            put("entryId", entryId)
                            put("testName", draft.testName)
                            put("autoValue", lineComm.autoCommissionPaise)
                            put("manualValue", lineComm.commissionPaise)
                            put("rateType", lineComm.rateType.name)
                            put("rateValue", lineComm.rateValue)
                        }.toString()
                    )
                )
            }
        }

        val existingCounter = serialCounterDao.getForDate(request.entryDate)
        val maxSerial = maxOf(existingCounter?.highestSerial ?: 0, serialNo)
        serialCounterDao.upsert(
            SerialCounterEntity(
                id = existingCounter?.id ?: UUID.randomUUID().toString(),
                entryDate = request.entryDate,
                highestSerial = maxSerial,
                updatedAt = now
            )
        )

        val payMethod = request.autoPayMethod ?: settings.autoPayMethod
        val reversedIds = paymentDao.getAllReversedPaymentIds().toHashSet()
        val existingActiveAuto = if (existing != null) {
            paymentDao.getByEntryId(entryId).filter {
                it.source == PaymentSource.AUTO &&
                    !it.isReversal &&
                    it.amountPaise > 0L &&
                    !reversedIds.contains(it.id)
            }
        } else {
            emptyList()
        }

        var insertedAutoPayment: PaymentEntity? = null
        if (existing != null) {
            val hasExistingActiveAuto = existingActiveAuto.isNotEmpty()
            val wantAutoPayNow = settings.autoPayOnEntrySave &&
                (request.payCommissionNow ?: hasExistingActiveAuto)
            val doctorChanged = doctor?.id != existing.entry.doctorId
            val commissionChanged = engineResult.totalCommissionPaise != existing.entry.totalCommissionPaise
            val dateChanged = entryEntity.entryDate != existing.entry.entryDate

            if (hasExistingActiveAuto) {
                if (doctorChanged || commissionChanged || dateChanged || !wantAutoPayNow) {
                    existingActiveAuto.forEach { orig ->
                        val reversal = PaymentEntity(
                            doctorId = orig.doctorId,
                            paymentDate = orig.paymentDate,
                            amountPaise = -orig.amountPaise,
                            method = orig.method,
                            reference = "AUTO REVERSAL #${existing.entry.serialNo}",
                            notes = "Auto-payment reversed on entry edit (#${existing.entry.serialNo} ${entryEntity.patientName})",
                            isReversal = true,
                            reversedPaymentId = orig.id,
                            entryId = entryId,
                            source = PaymentSource.AUTO,
                            createdAt = now,
                            updatedAt = now
                        )
                        paymentDao.insert(reversal)
                    }
                    if (wantAutoPayNow && doctor != null && engineResult.totalCommissionPaise > 0L) {
                        val newAuto = PaymentEntity(
                            doctorId = doctor.id,
                            paymentDate = entryEntity.entryDate,
                            amountPaise = engineResult.totalCommissionPaise,
                            method = payMethod,
                            reference = "AUTO #${entryEntity.serialNo} ${entryEntity.patientName}",
                            notes = "Auto-paid on entry save (#${entryEntity.serialNo})",
                            isReversal = false,
                            reversedPaymentId = null,
                            entryId = entryId,
                            source = PaymentSource.AUTO,
                            createdAt = now,
                            updatedAt = now
                        )
                        paymentDao.insert(newAuto)
                        insertedAutoPayment = newAuto
                    }
                }
            } else if (wantAutoPayNow && doctor != null && engineResult.totalCommissionPaise > 0L) {
                val newAuto = PaymentEntity(
                    doctorId = doctor.id,
                    paymentDate = entryEntity.entryDate,
                    amountPaise = engineResult.totalCommissionPaise,
                    method = payMethod,
                    reference = "AUTO #${entryEntity.serialNo} ${entryEntity.patientName}",
                    notes = "Auto-paid on entry save (#${entryEntity.serialNo})",
                    isReversal = false,
                    reversedPaymentId = null,
                    entryId = entryId,
                    source = PaymentSource.AUTO,
                    createdAt = now,
                    updatedAt = now
                )
                paymentDao.insert(newAuto)
                insertedAutoPayment = newAuto
            }
        } else {
            if (doctor != null &&
                engineResult.totalCommissionPaise > 0L &&
                settings.autoPayOnEntrySave &&
                (request.payCommissionNow ?: true)
            ) {
                val newAuto = PaymentEntity(
                    doctorId = doctor.id,
                    paymentDate = entryEntity.entryDate,
                    amountPaise = engineResult.totalCommissionPaise,
                    method = payMethod,
                    reference = "AUTO #${entryEntity.serialNo} ${entryEntity.patientName}",
                    notes = "Auto-paid on entry save (#${entryEntity.serialNo})",
                    isReversal = false,
                    reversedPaymentId = null,
                    entryId = entryId,
                    source = PaymentSource.AUTO,
                    createdAt = now,
                    updatedAt = now
                )
                paymentDao.insert(newAuto)
                insertedAutoPayment = newAuto
            }
        }

        return EntrySaveResult(
            details = PatientEntryWithDetails(
                entry = entryEntity,
                tests = entryTestEntities,
                commissions = commissionEntities
            ),
            autoPaidPaise = insertedAutoPayment?.amountPaise ?: 0L,
            autoPayment = insertedAutoPayment
        )
    }

    suspend fun deletePatientEntry(entryId: String) {
        db.withTransaction {
            val existing = entryDao.getWithDetailsById(entryId) ?: return@withTransaction
            val monthKey = DateUtils.monthKeyOf(existing.entry.entryDate)
            if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                throw MonthLockedException(monthKey)
            }
            val now = System.currentTimeMillis()
            val entryPayments = paymentDao.getByEntryId(entryId)
            val reversedIds = paymentDao.getAllReversedPaymentIds().toHashSet()
            val activeAutoPayments = entryPayments.filter {
                it.source == PaymentSource.AUTO &&
                    !it.isReversal &&
                    it.amountPaise > 0L &&
                    !reversedIds.contains(it.id)
            }
            val createdReversals = activeAutoPayments.map { orig ->
                val reversal = PaymentEntity(
                    doctorId = orig.doctorId,
                    paymentDate = orig.paymentDate,
                    amountPaise = -orig.amountPaise,
                    method = orig.method,
                    reference = "AUTO REVERSAL #${existing.entry.serialNo}",
                    notes = "Auto-payment reversed on entry delete (#${existing.entry.serialNo} ${existing.entry.patientName})",
                    isReversal = true,
                    reversedPaymentId = orig.id,
                    entryId = existing.entry.id,
                    source = PaymentSource.AUTO,
                    createdAt = now,
                    updatedAt = now
                )
                paymentDao.insert(reversal)
                reversal
            }.toMutableList()
            val remainingNetAuto = entryPayments
                .filter { it.source == PaymentSource.AUTO }
                .sumOf { it.amountPaise } + createdReversals.sumOf { it.amountPaise }
            if (remainingNetAuto > 0L && existing.entry.doctorId != null) {
                val residualReversal = PaymentEntity(
                    doctorId = existing.entry.doctorId,
                    paymentDate = existing.entry.entryDate,
                    amountPaise = -remainingNetAuto,
                    method = activeAutoPayments.lastOrNull()?.method ?: getSettings().autoPayMethod,
                    reference = "AUTO REVERSAL #${existing.entry.serialNo}",
                    notes = "Residual auto-payment reversed on entry delete (#${existing.entry.serialNo} ${existing.entry.patientName})",
                    isReversal = true,
                    reversedPaymentId = null,
                    entryId = existing.entry.id,
                    source = PaymentSource.AUTO,
                    createdAt = now,
                    updatedAt = now
                )
                paymentDao.insert(residualReversal)
                createdReversals.add(residualReversal)
            }
            val snapshotJson = buildEntrySnapshotJson(existing, createdReversals, entryPayments)
            val revSuffix = if (createdReversals.isNotEmpty()) " + Auto-Pay Reversed" else ""
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.ENTRY_DELETE,
                    entityType = "PATIENT_ENTRY",
                    entityId = existing.entry.id,
                    summary = "Deleted Serial #${existing.entry.serialNo} (${existing.entry.entryDate}) - ${existing.entry.patientName} (${MoneyUtils.formatPaise(existing.entry.finalCollectedPaise)})$revSuffix",
                    snapshotJson = snapshotJson
                )
            )
            entryDao.deleteEntryById(entryId)
        }
    }

    suspend fun saveDoctor(doctor: DoctorEntity) {
        val now = System.currentTimeMillis()
        val toSave = doctor.copy(name = doctor.name.trim(), updatedAt = now)
        db.withTransaction {
            val prev = doctorDao.getById(toSave.id)
            doctorDao.upsert(toSave)
            if (prev != null && (prev.defaultCommissionType != toSave.defaultCommissionType ||
                        prev.defaultCommissionValue != toSave.defaultCommissionValue)
            ) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.RATE_CHANGE,
                        entityType = "DOCTOR",
                        entityId = toSave.id,
                        summary = "Updated default commission for ${toSave.name}",
                        snapshotJson = JSONObject().apply {
                            put("doctorId", toSave.id)
                            put("doctorName", toSave.name)
                            put("type", toSave.defaultCommissionType.name)
                            put("value", toSave.defaultCommissionValue)
                        }.toString()
                    )
                )
            }
        }
    }

    suspend fun toggleDoctorActive(doctorId: String) {
        val doc = doctorDao.getById(doctorId) ?: return
        doctorDao.upsert(doc.copy(isActive = !doc.isActive, updatedAt = System.currentTimeMillis()))
    }

    suspend fun saveTest(test: TestCatalogEntity) {
        val now = System.currentTimeMillis()
        val defaultCategory = when (test.department) {
            TestDepartment.USG -> "Ultrasound"
            TestDepartment.PATHOLOGY -> "Pathology"
            TestDepartment.XRAY -> "X-Ray"
        }
        val toSave = test.copy(
            name = test.name.trim(),
            category = test.category.trim().ifEmpty { defaultCategory },
            updatedAt = now
        )
        db.withTransaction {
            val prev = testDao.getById(toSave.id)
            testDao.upsert(toSave)
            if (prev != null && prev.defaultPricePaise != toSave.defaultPricePaise) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.PRICE_CHANGE,
                        entityType = "TEST_CATALOG",
                        entityId = toSave.id,
                        summary = "${toSave.name} price changed from ${MoneyUtils.formatPaise(prev.defaultPricePaise)} to ${MoneyUtils.formatPaise(toSave.defaultPricePaise)}",
                        snapshotJson = JSONObject().apply {
                            put("testId", toSave.id)
                            put("testName", toSave.name)
                            put("oldPricePaise", prev.defaultPricePaise)
                            put("newPricePaise", toSave.defaultPricePaise)
                        }.toString()
                    )
                )
            }
        }
    }

    /**
     * Atomically replaces the entire test catalog and its special doctor+test rates
     * with the 78 standard tests (39 Pathology, 28 X-Ray, 11 USG).
     * Existing patient entries, entry tests (snapshots), commissions, payments,
     * and locked months remain completely intact because entry_tests has no FK to tests_catalog.
     */
    suspend fun replaceCatalogWithStandardTests(): Int {
        val now = System.currentTimeMillis()
        val items = StandardTests.buildCatalogEntities(now)
        db.withTransaction {
            rateDao.deleteAll()
            testDao.deleteAll()
            testDao.upsertAll(items)
        }
        return items.size
    }

    suspend fun loadStandardDoctors(): BulkDoctorLoadResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = doctorDao.getAll()
            val plan = StandardDoctors.prepareMergeInsert(existing, now)
            if (plan.insertedDoctors.isNotEmpty()) {
                doctorDao.insertAll(plan.insertedDoctors)
            }
            plan
        }
    }

    suspend fun seedStandardDoctorsOnFreshInstallIfEmpty(
        alreadySeeded: Boolean,
        markSeeded: suspend () -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (alreadySeeded || isRestoreInProgress || hasCompletedRestore) return@withContext false
        restoreAndSeedMutex.withLock {
            if (isRestoreInProgress || hasCompletedRestore) return@withLock false
            val currentCount = doctorDao.getRawCount()
            val seeded = if (currentCount == 0) {
                loadStandardDoctors()
                true
            } else {
                false
            }
            if (seeded) {
                markSeeded()
            }
            seeded
        }
    }

    suspend fun getDoctorDebugSnapshot(): DoctorDebugSnapshot = withContext(Dispatchers.IO) {
        db.withTransaction {
            DoctorDebugSnapshot(
                rawCount = doctorDao.getRawCount(),
                activeCount = doctorDao.getActiveCount(),
                first15 = doctorDao.getFirst15()
            )
        }
    }

    suspend fun deleteUnusedDoctors(): Int = withContext(Dispatchers.IO) {
        db.withTransaction {
            doctorDao.deleteUnusedDoctors()
        }
    }

    suspend fun seedStandardTestsOnFreshInstallIfEmpty(
        alreadySeeded: Boolean,
        markSeeded: suspend () -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (alreadySeeded || isRestoreInProgress || hasCompletedRestore) return@withContext false
        restoreAndSeedMutex.withLock {
            if (isRestoreInProgress || hasCompletedRestore) return@withLock false
            val current = testDao.getAll()
            val seeded = if (current.isEmpty()) {
                replaceCatalogWithStandardTests()
                true
            } else {
                false
            }
            if (seeded) {
                markSeeded()
            }
            seeded
        }
    }

    suspend fun scanDuplicates(): DuplicateScanPreview = withContext(Dispatchers.IO) {
        db.withTransaction {
            scanDuplicatesInternal()
        }
    }

    suspend fun mergeAndRemoveDuplicates(): DuplicateCleanupResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val preview = scanDuplicatesInternal()
            val mergedDocs = preview.extraDoctorCount
            val mergedTests = preview.extraTestCount
            if (mergedDocs == 0 && mergedTests == 0) {
                return@withTransaction DuplicateCleanupResult(0, 0)
            }

            val docMergeMap = mutableMapOf<String, String>()
            preview.doctorGroups.forEach { g ->
                g.duplicates.forEach { dup -> docMergeMap[dup.id] = g.kept.id }
            }
            val testMergeMap = mutableMapOf<String, String>()
            preview.testGroups.forEach { g ->
                g.duplicates.forEach { dup -> testMergeMap[dup.id] = g.kept.id }
            }

            // Deduplicate and repoint doctor_test_rates before deleting duplicate doctors/tests
            val allRates = rateDao.getAll()
            val ratesByTargetPair = allRates.groupBy { rate ->
                val targetDoc = docMergeMap[rate.doctorId] ?: rate.doctorId
                val targetTest = testMergeMap[rate.testId] ?: rate.testId
                targetDoc to targetTest
            }
            ratesByTargetPair.forEach { (targetPair, groupRates) ->
                val (targetDoc, targetTest) = targetPair
                val needsTouch = groupRates.size > 1 || groupRates.any {
                    it.doctorId != targetDoc || it.testId != targetTest
                }
                if (needsTouch) {
                    val sorted = groupRates.sortedWith(
                        compareByDescending<DoctorTestRateEntity> {
                            it.doctorId == targetDoc && it.testId == targetTest
                        }.thenByDescending { it.updatedAt }
                    )
                    val winner = sorted.first()
                    sorted.drop(1).forEach { loser -> rateDao.deleteById(loser.id) }
                    if (winner.doctorId != targetDoc || winner.testId != targetTest) {
                        rateDao.upsert(
                            winner.copy(
                                doctorId = targetDoc,
                                testId = targetTest,
                                updatedAt = now
                            )
                        )
                    }
                }
            }

            // Repoint entries, entry_commissions, payments, and merge doctor opening balances
            preview.doctorGroups.forEach { group ->
                val mergedOpening = (listOf(group.kept) + group.duplicates).sumOf { it.openingBalancePaise }
                if (mergedOpening != group.kept.openingBalancePaise) {
                    doctorDao.upsert(
                        group.kept.copy(
                            openingBalancePaise = mergedOpening,
                            updatedAt = now
                        )
                    )
                }
                group.duplicates.forEach { dup ->
                    entryDao.repointDoctorId(dup.id, group.kept.id)
                    entryDao.repointCommissionDoctorId(dup.id, group.kept.id)
                    paymentDao.repointDoctorId(dup.id, group.kept.id)
                }
            }

            // Repoint entry_tests testId without altering snapshots, prices, or commissions
            preview.testGroups.forEach { group ->
                group.duplicates.forEach { dup ->
                    entryDao.repointTestId(dup.id, group.kept.id)
                }
            }

            val dupDoctorIds = preview.doctorGroups.flatMap { g -> g.duplicates.map { it.id } }
            dupDoctorIds.chunked(500).forEach { chunk ->
                doctorDao.deleteByIds(chunk)
            }

            val dupTestIds = preview.testGroups.flatMap { g -> g.duplicates.map { it.id } }
            dupTestIds.chunked(500).forEach { chunk ->
                testDao.deleteByIds(chunk)
            }

            val snapshot = JSONObject().apply {
                put("mergedDoctorsCount", mergedDocs)
                put("mergedTestsCount", mergedTests)
                put("doctorGroups", JSONArray().apply {
                    preview.doctorGroups.forEach { g ->
                        put(JSONObject().apply {
                            put("name", g.displayName)
                            put("clinic", g.clinic)
                            put("keptId", g.kept.id)
                            put("removedCount", g.duplicates.size)
                        })
                    }
                })
                put("testGroups", JSONArray().apply {
                    preview.testGroups.forEach { g ->
                        put(JSONObject().apply {
                            put("name", g.displayName)
                            put("department", g.department.name)
                            put("keptId", g.kept.id)
                            put("removedCount", g.duplicates.size)
                        })
                    }
                })
            }.toString()

            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.DUPLICATE_CLEANUP,
                    entityType = "DUPLICATE_CLEANUP",
                    entityId = "cleanup_$now",
                    summary = "Merged $mergedDocs duplicate doctors, $mergedTests duplicate tests",
                    snapshotJson = snapshot,
                    createdAt = now,
                    updatedAt = now
                )
            )

            DuplicateCleanupResult(
                mergedDoctorsCount = mergedDocs,
                mergedTestsCount = mergedTests
            )
        }
    }

    private suspend fun scanDuplicatesInternal(): DuplicateScanPreview {
        val doctors = doctorDao.getAll()
        val tests = testDao.getAll()
        val entries = entryDao.getAllEntries()
        val entryTests = entryDao.getAllEntryTests()
        val payments = paymentDao.getAll()
        val rates = rateDao.getAll()

        val entryCountByDoc = entries.mapNotNull { it.doctorId }.groupingBy { it }.eachCount()
        val paymentCountByDoc = payments.groupingBy { it.doctorId }.eachCount()
        val rateCountByDoc = rates.groupingBy { it.doctorId }.eachCount()

        val entryTestCountByTest = entryTests.mapNotNull { it.testId }.groupingBy { it }.eachCount()
        val rateCountByTest = rates.groupingBy { it.testId }.eachCount()

        val doctorGroups = doctors
            .groupBy { StandardDoctors.doctorKey(it.name, it.clinic) }
            .filterValues { it.size > 1 }
            .map { (key, group) ->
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
                DuplicateDoctorGroup(
                    key = key,
                    displayName = kept.name,
                    clinic = kept.clinic,
                    kept = kept,
                    duplicates = sorted.drop(1)
                )
            }
            .sortedBy { it.displayName.lowercase() }

        val testGroups = tests
            .groupBy { StandardTests.testKey(it.department, it.name) }
            .filterValues { it.size > 1 }
            .map { (key, group) ->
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
                DuplicateTestGroup(
                    key = key,
                    displayName = kept.name,
                    department = kept.department,
                    kept = kept,
                    duplicates = sorted.drop(1)
                )
            }
            .sortedBy { it.displayName.lowercase() }

        return DuplicateScanPreview(
            doctorGroups = doctorGroups,
            testGroups = testGroups
        )
    }

    suspend fun saveDoctorTestRate(
        doctorId: String,
        testId: String,
        rateType: CommissionRateType,
        rateValue: Long
    ) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = rateDao.getRate(doctorId, testId)
            val entity = DoctorTestRateEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                doctorId = doctorId,
                testId = testId,
                commissionType = rateType,
                commissionValue = rateValue.coerceAtLeast(0L),
                updatedAt = now
            )
            rateDao.upsert(entity)
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.RATE_CHANGE,
                    entityType = "DOCTOR_TEST_RATE",
                    entityId = entity.id,
                    summary = "Updated special rate for doctor $doctorId on test $testId",
                    snapshotJson = JSONObject().apply {
                        put("doctorId", doctorId)
                        put("testId", testId)
                        put("type", rateType.name)
                        put("value", rateValue)
                    }.toString()
                )
            )
        }
    }

    suspend fun deleteDoctorTestRate(rateId: String) {
        rateDao.deleteById(rateId)
    }

    suspend fun getDoctorPendingPaise(doctorId: String): Long {
        val doctor = doctorDao.getById(doctorId) ?: return 0L
        val entries = entryDao.getAllEntries().filter { it.doctorId == doctorId }
        val totalCommission = entries.sumOf { it.totalCommissionPaise }
        val netPaid = paymentDao.getNetPaidForDoctor(doctorId)
        return doctor.openingBalancePaise + totalCommission - netPaid
    }

    suspend fun recordPayment(
        doctorId: String,
        paymentDate: String,
        amountPaise: Long,
        method: PaymentMethod,
        reference: String,
        notes: String
    ): PaymentEntity {
        require(amountPaise > 0L) { "Payment amount must be greater than zero" }
        val monthKey = DateUtils.monthKeyOf(paymentDate)
        return db.withTransaction {
            if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                throw MonthLockedException(monthKey)
            }
            val doctor = doctorDao.getById(doctorId)
                ?: throw IllegalArgumentException("Doctor not found")
            val entries = entryDao.getAllEntries().filter { it.doctorId == doctorId }
            val totalCommission = entries.sumOf { it.totalCommissionPaise }
            val netPaid = paymentDao.getNetPaidForDoctor(doctorId)
            val pending = doctor.openingBalancePaise + totalCommission - netPaid
            if (amountPaise > pending) {
                throw OverpaymentException(pending, amountPaise)
            }

            val now = System.currentTimeMillis()
            val payment = PaymentEntity(
                doctorId = doctorId,
                paymentDate = paymentDate,
                amountPaise = amountPaise,
                method = method,
                reference = reference.trim(),
                notes = notes.trim(),
                isReversal = false,
                reversedPaymentId = null,
                createdAt = now,
                updatedAt = now
            )
            paymentDao.insert(payment)
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.PAYMENT_ADDED,
                    entityType = "PAYMENT",
                    entityId = payment.id,
                    summary = "Paid ${MoneyUtils.formatPaise(amountPaise)} to ${doctor.name} via ${method.name}",
                    snapshotJson = JSONObject().apply {
                        put("paymentId", payment.id)
                        put("doctorId", doctorId)
                        put("doctorName", doctor.name)
                        put("amountPaise", amountPaise)
                        put("method", method.name)
                        put("paymentDate", paymentDate)
                    }.toString()
                )
            )
            payment
        }
    }

    suspend fun reversePayment(originalPaymentId: String, reversalDate: String, reason: String): PaymentEntity {
        val monthKey = DateUtils.monthKeyOf(reversalDate)
        return db.withTransaction {
            if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                throw MonthLockedException(monthKey)
            }
            val original = paymentDao.getById(originalPaymentId)
                ?: throw IllegalArgumentException("Original payment not found")
            require(!original.isReversal && original.amountPaise > 0L) {
                "Cannot reverse a reversal row"
            }
            val alreadyReversed = paymentDao.getAll().any { it.reversedPaymentId == originalPaymentId }
            require(!alreadyReversed) { "Payment has already been reversed" }

            val now = System.currentTimeMillis()
            val reversal = PaymentEntity(
                doctorId = original.doctorId,
                paymentDate = reversalDate,
                amountPaise = -original.amountPaise,
                method = original.method,
                reference = "REV-${original.reference}".trimEnd('-'),
                notes = reason.ifBlank { "Reversal of payment on ${original.paymentDate}" },
                isReversal = true,
                reversedPaymentId = original.id,
                entryId = original.entryId,
                source = PaymentSource.MANUAL,
                createdAt = now,
                updatedAt = now
            )
            paymentDao.insert(reversal)
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.PAYMENT_REVERSAL,
                    entityType = "PAYMENT",
                    entityId = reversal.id,
                    summary = "Reversed payment ${MoneyUtils.formatPaise(original.amountPaise)} (${original.paymentDate})",
                    snapshotJson = JSONObject().apply {
                        put("reversalId", reversal.id)
                        put("originalPaymentId", original.id)
                        put("doctorId", original.doctorId)
                        put("amountPaise", reversal.amountPaise)
                    }.toString()
                )
            )
            reversal
        }
    }

    suspend fun lockMonth(monthKey: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            if (lockedMonthDao.getByMonthKey(monthKey) == null) {
                lockedMonthDao.insert(LockedMonthEntity(monthKey = monthKey, lockedAt = now, updatedAt = now))
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.MONTH_LOCK,
                        entityType = "MONTH_LOCK",
                        entityId = monthKey,
                        summary = "Locked month $monthKey",
                        snapshotJson = JSONObject().apply { put("monthKey", monthKey) }.toString()
                    )
                )
            }
        }
    }

    suspend fun unlockMonth(monthKey: String) {
        db.withTransaction {
            if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                lockedMonthDao.deleteByMonthKey(monthKey)
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.MONTH_UNLOCK,
                        entityType = "MONTH_LOCK",
                        entityId = monthKey,
                        summary = "Unlocked month $monthKey",
                        snapshotJson = JSONObject().apply { put("monthKey", monthKey) }.toString()
                    )
                )
            }
        }
    }

    suspend fun recheckSerialsAfterRestore() {
        db.withTransaction {
            val allEntries = entryDao.getAllEntries()
            val byDate = allEntries.groupBy { it.entryDate }
            val now = System.currentTimeMillis()
            val newCounters = mutableListOf<SerialCounterEntity>()
            byDate.forEach { (date, entriesOnDate) ->
                val seen = HashSet<Int>()
                val duplicates = mutableListOf<PatientEntryEntity>()
                entriesOnDate.sortedBy { it.serialNo }.forEach { entry ->
                    if (entry.serialNo <= 0 || !seen.add(entry.serialNo)) {
                        duplicates.add(entry)
                    }
                }
                if (duplicates.isNotEmpty()) {
                    duplicates.forEach { dup ->
                        val nextFree = SerialManager.nextAvailableSerial(seen)
                        seen.add(nextFree)
                        entryDao.updateEntry(dup.copy(serialNo = nextFree, updatedAt = now))
                    }
                }
                val maxSerial = seen.maxOrNull() ?: 0
                val existingCounter = serialCounterDao.getForDate(date)
                newCounters.add(
                    SerialCounterEntity(
                        id = existingCounter?.id ?: UUID.randomUUID().toString(),
                        entryDate = date,
                        highestSerial = maxOf(existingCounter?.highestSerial ?: 0, maxSerial),
                        updatedAt = now
                    )
                )
            }
            if (newCounters.isNotEmpty()) {
                serialCounterDao.upsertAll(newCounters)
            }
        }
    }

    private fun buildEntrySnapshotJson(
        details: PatientEntryWithDetails,
        autoPaymentReversals: List<PaymentEntity> = emptyList(),
        entryPayments: List<PaymentEntity> = emptyList()
    ): String {
        val root = JSONObject()
        val e = details.entry
        root.put("id", e.id)
        root.put("entryDate", e.entryDate)
        root.put("serialNo", e.serialNo)
        root.put("patientName", e.patientName)
        root.put("patientAge", e.patientAge ?: JSONObject.NULL)
        root.put("patientGender", e.patientGender.name)
        root.put("patientMobile", e.patientMobile)
        root.put("doctorId", e.doctorId ?: JSONObject.NULL)
        root.put("doctorNameSnapshot", e.doctorNameSnapshot)
        root.put("totalOriginalPricePaise", e.totalOriginalPricePaise)
        root.put("discountPaise", e.discountPaise)
        root.put("finalCollectedPaise", e.finalCollectedPaise)
        root.put("totalCommissionPaise", e.totalCommissionPaise)
        root.put("manualOverrideType", e.manualOverrideType.name)
        root.put("manualOverrideValue", e.manualOverrideValue)
        val testsArr = JSONArray()
        details.tests.forEach { t ->
            testsArr.put(JSONObject().apply {
                put("id", t.id)
                put("testId", t.testId ?: JSONObject.NULL)
                put("testNameSnapshot", t.testNameSnapshot)
                put("departmentSnapshot", t.departmentSnapshot.name)
                put("levelSnapshot", t.levelSnapshot.name)
                put("catalogPricePaise", t.catalogPricePaise)
                put("entryPricePaise", t.entryPricePaise)
            })
        }
        root.put("tests", testsArr)
        val commArr = JSONArray()
        details.commissions.forEach { c ->
            commArr.put(JSONObject().apply {
                put("id", c.id)
                put("entryTestId", c.entryTestId)
                put("sourceRule", c.sourceRule.name)
                put("rateType", c.rateType.name)
                put("rateValue", c.rateValue)
                put("basePricePaise", c.basePricePaise)
                put("commissionPaise", c.commissionPaise)
            })
        }
        root.put("commissions", commArr)
        if (entryPayments.isNotEmpty()) {
            val payArr = JSONArray()
            entryPayments.forEach { p ->
                payArr.put(JSONObject().apply {
                    put("paymentId", p.id)
                    put("doctorId", p.doctorId)
                    put("paymentDate", p.paymentDate)
                    put("amountPaise", p.amountPaise)
                    put("method", p.method.name)
                    put("reference", p.reference)
                    put("source", p.source.name)
                    put("isReversal", p.isReversal)
                })
            }
            root.put("entryPayments", payArr)
        }
        if (autoPaymentReversals.isNotEmpty()) {
            val revArr = JSONArray()
            autoPaymentReversals.forEach { rev ->
                revArr.put(JSONObject().apply {
                    put("reversalPaymentId", rev.id)
                    put("originalPaymentId", rev.reversedPaymentId ?: JSONObject.NULL)
                    put("entryId", rev.entryId ?: JSONObject.NULL)
                    put("doctorId", rev.doctorId)
                    put("paymentDate", rev.paymentDate)
                    put("amountPaise", rev.amountPaise)
                    put("method", rev.method.name)
                    put("reference", rev.reference)
                    put("source", rev.source.name)
                })
            }
            root.put("autoPaymentReversals", revArr)
        }
        return root.toString()
    }

    suspend fun getEntriesForAllDoctorsInRange(
        fromDate: String,
        toDate: String
    ): List<PatientEntryWithDetails> = withContext(Dispatchers.IO) {
        val effectiveFrom = if (fromDate <= toDate) fromDate else toDate
        val effectiveTo = if (fromDate <= toDate) toDate else fromDate
        entryDao.getEntriesWithDetailsJoinedDoctors(effectiveFrom, effectiveTo)
    }
}
