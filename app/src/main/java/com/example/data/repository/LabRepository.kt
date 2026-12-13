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
import com.example.data.model.CommissionRuleSource
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.AutoPaymentNormalizer
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.DuplicateEntryGroupPlan
import com.example.domain.ExistingEntryMatcher
import com.example.domain.LedgerFixRequest
import com.example.domain.LedgerFixResult
import com.example.domain.MoneyUtils
import com.example.domain.NewEntryFormExistingMatch
import com.example.domain.NormalizeAutoPreview
import com.example.domain.NormalizeAutoResult
import com.example.domain.PatientLedgerPlanner
import com.example.domain.PriceAllocationMode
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

data class PriceAdjustAuditLine(
    val testName: String,
    val oldPricePaise: Long,
    val newPricePaise: Long,
    val commissionPaise: Long
)

data class PriceAdjustmentAuditInfo(
    val listTotalPaise: Long,
    val receivedTotalPaise: Long,
    val allocationMode: PriceAllocationMode,
    val lines: List<PriceAdjustAuditLine> = emptyList()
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
    val autoPayMethod: PaymentMethod? = null,
    val priceAdjustment: PriceAdjustmentAuditInfo? = null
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
    val listPricePaise: Long = entryPricePaise,
    val manualCommissionType: CommissionRateType = CommissionRateType.NONE,
    val manualCommissionValue: Long = 0L
)

data class EntryMergeRequest(
    val targetEntryId: String,
    val addedTests: List<EntryTestDraft>,
    val incomingGender: Gender? = null,
    val incomingMobile: String = "",
    val payCommissionNow: Boolean? = null,
    val autoPayMethod: PaymentMethod? = null,
    val priceAdjustment: PriceAdjustmentAuditInfo? = null
)

data class EntryMergeResult(
    val details: PatientEntryWithDetails,
    val addedTestsCount: Int,
    val addedTotalPaise: Long,
    val addedCommissionPaise: Long,
    val autoPaidPaise: Long = 0L,
    val autoPayment: PaymentEntity? = null,
    val addedTestNames: List<String> = emptyList(),
    val skippedTestNames: List<String> = emptyList(),
    val targetSerialNo: Int = details.entry.serialNo
)

sealed class PatientEntrySaveOutcome {
    data class SavedNew(val result: EntrySaveResult) : PatientEntrySaveOutcome()
    data class Merged(val result: EntryMergeResult) : PatientEntrySaveOutcome()
    data class AlreadyEntered(
        val targetEntry: PatientEntryWithDetails,
        val skippedTestNames: List<String>
    ) : PatientEntrySaveOutcome()
    data class NeedsMergeChoice(val candidates: List<NewEntryFormExistingMatch>) : PatientEntrySaveOutcome()
}

data class DuplicateEntryMergeResult(
    val groupsMergedCount: Int,
    val entriesRemovedCount: Int,
    val commissionCorrectedPaise: Long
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
    val mergedCount: Int get() = mergedResults.count { it.addedTestsCount > 0 }
    val skippedCount: Int get() = mergedResults.count { it.addedTestsCount == 0 }
}

data class DeleteEntryResult(
    val entryDate: String,
    val deletedSerialNo: Int,
    val renumberedCount: Int,
    val auditLogId: String = "",
    val removedAutoPayment: Boolean = false
)

data class BatchDeleteEntriesResult(
    val deletedCount: Int,
    val totalRenumberedCount: Int,
    val auditLogIds: List<String>,
    val removedAutoPaymentsCount: Int
)

data class UndoDeleteEntriesResult(
    val restoredCount: Int,
    val restoredSerials: List<Int>
)

data class DeletePaymentResult(
    val deletedPayment: PaymentEntity,
    val deletedLinkedCount: Int,
    val doctorName: String,
    val updatedPendingPaise: Long
)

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
            val breakdown = PatientLedgerPlanner.computeDoctorPendingBreakdown(
                openingBalancePaise = doc.openingBalancePaise,
                docEntries = docEntries.map { it.entry },
                docPayments = docPayments
            )
            DoctorBalanceSummary(
                doctor = doc,
                totalBilledPaise = totalBilled,
                totalCommissionPaise = breakdown.totalEntriesCommissionPaise,
                netPaidPaise = breakdown.totalPaidAllModesPaise,
                pendingPaise = breakdown.pendingPaise,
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
            renumberSerialsAfterDelete = current.renumberSerialsAfterDelete,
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

    suspend fun updateRenumberSerialsAfterDelete(enabled: Boolean) {
        val current = getSettings()
        val updated = current.copy(
            renumberSerialsAfterDelete = enabled,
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

    suspend fun saveOrAutoMergePatientEntry(
        request: EntrySaveRequest,
        autoMergeEnabled: Boolean,
        bypassAutoMerge: Boolean = false,
        explicitMergeTargetEntryId: String? = null
    ): PatientEntrySaveOutcome {
        return db.withTransaction {
            val now = System.currentTimeMillis()
            if (explicitMergeTargetEntryId != null) {
                val mergeRes = mergeIntoExistingInsideTx(
                    EntryMergeRequest(
                        targetEntryId = explicitMergeTargetEntryId,
                        addedTests = request.tests,
                        incomingGender = request.patientGender,
                        incomingMobile = request.patientMobile,
                        payCommissionNow = request.payCommissionNow,
                        autoPayMethod = request.autoPayMethod,
                        priceAdjustment = request.priceAdjustment
                    ),
                    now = now
                )
                return@withTransaction if (mergeRes.addedTestsCount == 0) {
                    PatientEntrySaveOutcome.AlreadyEntered(
                        targetEntry = mergeRes.details,
                        skippedTestNames = mergeRes.skippedTestNames
                    )
                } else {
                    PatientEntrySaveOutcome.Merged(mergeRes)
                }
            }

            if (request.existingEntryId == null && !bypassAutoMerge) {
                val targetMonth = DateUtils.monthKeyOf(request.entryDate)
                if (lockedMonthDao.getByMonthKey(targetMonth) != null) {
                    throw MonthLockedException(targetMonth)
                }
                val sameDateEntries = entryDao.getWithDetailsByDate(request.entryDate)
                val matches = ExistingEntryMatcher.findMatchesForNewEntryForm(
                    patientName = request.patientName,
                    patientAge = request.patientAge,
                    doctorId = request.doctorId,
                    entryDate = request.entryDate,
                    existingEntries = sameDateEntries
                )
                if (matches.isNotEmpty()) {
                    if (autoMergeEnabled && matches.size == 1 && !matches[0].isUnsure) {
                        val mergeRes = mergeIntoExistingInsideTx(
                            EntryMergeRequest(
                                targetEntryId = matches[0].targetEntry.entry.id,
                                addedTests = request.tests,
                                incomingGender = request.patientGender,
                                incomingMobile = request.patientMobile,
                                payCommissionNow = request.payCommissionNow,
                                autoPayMethod = request.autoPayMethod,
                                priceAdjustment = request.priceAdjustment
                            ),
                            now = now
                        )
                        return@withTransaction if (mergeRes.addedTestsCount == 0) {
                            PatientEntrySaveOutcome.AlreadyEntered(
                                targetEntry = mergeRes.details,
                                skippedTestNames = mergeRes.skippedTestNames
                            )
                        } else {
                            PatientEntrySaveOutcome.Merged(mergeRes)
                        }
                    } else {
                        return@withTransaction PatientEntrySaveOutcome.NeedsMergeChoice(matches)
                    }
                }
            }

            PatientEntrySaveOutcome.SavedNew(saveSingleEntryInsideTx(request, now))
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

    suspend fun mergeDuplicateEntryGroupsAtomic(
        selectedGroups: List<DuplicateEntryGroupPlan>
    ): DuplicateEntryMergeResult {
        require(selectedGroups.isNotEmpty()) { "Select at least one duplicate group to merge" }
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val settings = getSettings()
            val reversedIds = paymentDao.getAllReversedPaymentIds().toHashSet()

            var groupsMergedCount = 0
            var entriesRemovedCount = 0
            var totalCommissionCorrectedPaise = 0L

            val groupSnapshots = JSONArray()
            val removedSerialsByDate = linkedMapOf<String, MutableList<Int>>()

            selectedGroups.forEach { plan ->
                val freshEntries = plan.allEntries.mapNotNull { entryDao.getWithDetailsById(it.entry.id) }
                    .sortedWith(
                        compareBy<PatientEntryWithDetails> { it.entry.serialNo }
                            .thenBy { it.entry.createdAt }
                            .thenBy { it.entry.id }
                    )
                if (freshEntries.size < 2) return@forEach

                freshEntries.forEach { details ->
                    val mk = DateUtils.monthKeyOf(details.entry.entryDate)
                    if (lockedMonthDao.getByMonthKey(mk) != null) {
                        throw MonthLockedException(mk)
                    }
                }

                val kept = freshEntries.first()
                val removed = freshEntries.drop(1)

                val acceptedTests = kept.tests.toMutableList()
                val newTestsForKept = mutableListOf<EntryTestEntity>()
                val newCommsForKept = mutableListOf<EntryCommissionEntity>()
                val addedTestNames = mutableListOf<String>()
                val droppedTestNames = mutableListOf<String>()

                removed.forEach { rem ->
                    val commByTestId = rem.commissions.associateBy { it.entryTestId }
                    rem.tests.forEach { t ->
                        val already = ExistingEntryMatcher.isTestAlreadyPresent(
                            testId = t.testId,
                            testName = t.testNameSnapshot,
                            department = t.departmentSnapshot,
                            existingTests = acceptedTests,
                            allowPathologyXrayFallback = false
                        )
                        if (already) {
                            droppedTestNames.add(t.testNameSnapshot)
                        } else {
                            acceptedTests.add(t)
                            addedTestNames.add(t.testNameSnapshot)
                            val movedTestId = UUID.randomUUID().toString()
                            val movedTest = t.copy(
                                id = movedTestId,
                                entryId = kept.entry.id,
                                updatedAt = now
                            )
                            newTestsForKept.add(movedTest)
                            val origComm = commByTestId[t.id]
                            if (origComm != null) {
                                newCommsForKept.add(
                                    origComm.copy(
                                        id = UUID.randomUUID().toString(),
                                        entryId = kept.entry.id,
                                        entryTestId = movedTestId,
                                        doctorId = kept.entry.doctorId,
                                        updatedAt = now
                                    )
                                )
                            }
                        }
                    }
                }

                // Fill blank mobile or OTHER gender if any removed entry has better info
                val betterGender = if (kept.entry.patientGender == Gender.OTHER) {
                    removed.firstOrNull { it.entry.patientGender != Gender.OTHER }?.entry?.patientGender
                        ?: kept.entry.patientGender
                } else {
                    kept.entry.patientGender
                }
                val betterMobile = if (kept.entry.patientMobile.isBlank()) {
                    removed.firstOrNull { it.entry.patientMobile.isNotBlank() }?.entry?.patientMobile?.trim()
                        ?: ""
                } else {
                    kept.entry.patientMobile
                }
                val betterAge = kept.entry.patientAge ?: removed.firstNotNullOfOrNull { it.entry.patientAge }

                val addedPricePaise = newTestsForKept.sumOf { it.entryPricePaise }
                val addedCommPaise = newCommsForKept.sumOf { it.commissionPaise }
                val newKeptTotalOriginal = kept.entry.totalOriginalPricePaise + addedPricePaise
                val newKeptFinalCollected = (newKeptTotalOriginal - kept.entry.discountPaise).coerceAtLeast(0L)
                val newKeptTotalCommission = kept.entry.totalCommissionPaise + addedCommPaise

                val oldGroupCommission = freshEntries.sumOf { it.entry.totalCommissionPaise }
                val commissionReduction = (oldGroupCommission - newKeptTotalCommission).coerceAtLeast(0L)

                if (newTestsForKept.isNotEmpty()) {
                    entryDao.insertEntryTests(newTestsForKept)
                }
                if (newCommsForKept.isNotEmpty()) {
                    entryDao.insertEntryCommissions(newCommsForKept)
                }
                val updatedKept = kept.entry.copy(
                    patientAge = betterAge,
                    patientGender = betterGender,
                    patientMobile = betterMobile,
                    totalOriginalPricePaise = newKeptTotalOriginal,
                    finalCollectedPaise = newKeptFinalCollected,
                    totalCommissionPaise = newKeptTotalCommission,
                    updatedAt = now
                )
                entryDao.updateEntry(updatedKept)

                // Hard-delete AUTO payments on removed duplicate entries (never create AUTO REVERSAL)
                var removedHadActiveAuto = false
                removed.forEach { rem ->
                    val remPayments = paymentDao.getByEntryId(rem.entry.id)
                    val remCls = PatientLedgerPlanner.classifyAutoPayments(remPayments)
                    if (remCls.activeAutoEntryIds.contains(rem.entry.id)) {
                        removedHadActiveAuto = true
                    }
                    val remAutoIdsToDelete = remPayments
                        .filter { remCls.isAutoRelated(it) }
                        .map { it.id }
                    if (remAutoIdsToDelete.isNotEmpty()) {
                        remAutoIdsToDelete.chunked(500).forEach { paymentDao.deleteByIds(it) }
                    }
                    removedSerialsByDate.getOrPut(rem.entry.entryDate) { mutableListOf() }
                        .add(rem.entry.serialNo)
                    entryDao.deleteEntryById(rem.entry.id)
                }

                // Sync single AUTO row on kept entry matching its updated commission
                val keptDoc = updatedKept.doctorId?.let { doctorDao.getById(it) }
                val keptExistingPayments = paymentDao.getByEntryId(updatedKept.id)
                val keptHasActiveAuto = PatientLedgerPlanner.classifyAutoPayments(keptExistingPayments)
                    .activeAutoEntryIds.contains(updatedKept.id)
                syncAutoPaymentInsideTx(
                    entry = updatedKept,
                    doctor = keptDoc,
                    settings = settings,
                    preferredMethod = settings.autoPayMethod,
                    explicitPayNow = if (keptHasActiveAuto || removedHadActiveAuto) true else false,
                    now = now,
                    isNewEntry = false
                )

                groupsMergedCount++
                entriesRemovedCount += removed.size
                totalCommissionCorrectedPaise += commissionReduction

                groupSnapshots.put(
                    JSONObject().apply {
                        put("entryDate", kept.entry.entryDate)
                        put("keptEntryId", kept.entry.id)
                        put("keptSerialNo", kept.entry.serialNo)
                        put("patientName", kept.entry.patientName)
                        put("removedSerials", JSONArray().apply { removed.forEach { put(it.entry.serialNo) } })
                        put("addedTestNames", JSONArray().apply { addedTestNames.forEach { put(it) } })
                        put("droppedTestNames", JSONArray().apply { droppedTestNames.forEach { put(it) } })
                        put("oldGroupCommissionPaise", oldGroupCommission)
                        put("newKeptCommissionPaise", newKeptTotalCommission)
                        put("commissionReductionPaise", commissionReduction)
                    }
                )
            }

            if (groupsMergedCount > 0) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.DUPLICATE_ENTRY_MERGE,
                        entityType = "PATIENT_ENTRY",
                        entityId = "dup_entry_merge_$now",
                        summary = "Merged $groupsMergedCount duplicate group(s), removed $entriesRemovedCount duplicate entr${if (entriesRemovedCount == 1) "y" else "ies"}, commission reduced by ${MoneyUtils.formatPaise(totalCommissionCorrectedPaise)}",
                        snapshotJson = JSONObject().apply {
                            put("groupsMerged", groupsMergedCount)
                            put("entriesRemoved", entriesRemovedCount)
                            put("commissionCorrectedPaise", totalCommissionCorrectedPaise)
                            put("groups", groupSnapshots)
                        }.toString(),
                        createdAt = now,
                        updatedAt = now
                    )
                )
                if (settings.renumberSerialsAfterDelete) {
                    removedSerialsByDate.forEach { (date, serials) ->
                        renumberAfterDeleteInsideTx(date, serials, now)
                    }
                }
            }

            DuplicateEntryMergeResult(
                groupsMergedCount = groupsMergedCount,
                entriesRemovedCount = entriesRemovedCount,
                commissionCorrectedPaise = totalCommissionCorrectedPaise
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

        val runningExisting = existing.tests.toMutableList()
        val filteredDrafts = mutableListOf<EntryTestDraft>()
        val skippedNames = mutableListOf<String>()
        request.addedTests.forEach { draft ->
            val already = ExistingEntryMatcher.isTestAlreadyPresent(
                testId = draft.testId,
                testName = draft.testName,
                department = draft.department,
                existingTests = runningExisting,
                allowPathologyXrayFallback = false
            )
            if (already) {
                skippedNames.add(draft.testName)
            } else {
                filteredDrafts.add(draft)
                runningExisting.add(
                    EntryTestEntity(
                        entryId = existing.entry.id,
                        testId = draft.testId,
                        testNameSnapshot = draft.testName,
                        categorySnapshot = draft.category,
                        levelSnapshot = draft.level,
                        departmentSnapshot = draft.department,
                        catalogPricePaise = draft.catalogPricePaise,
                        entryPricePaise = draft.entryPricePaise
                    )
                )
            }
        }

        if (filteredDrafts.isEmpty()) {
            return EntryMergeResult(
                details = existing,
                addedTestsCount = 0,
                addedTotalPaise = 0L,
                addedCommissionPaise = 0L,
                autoPaidPaise = 0L,
                autoPayment = null,
                addedTestNames = emptyList(),
                skippedTestNames = skippedNames,
                targetSerialNo = existing.entry.serialNo
            )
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
            lines = filteredDrafts.map {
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
        val newTestEntities = filteredDrafts.map { draft ->
            val adjustedPrice = draft.entryPricePaise.coerceAtLeast(0L)
            EntryTestEntity(
                id = UUID.randomUUID().toString(),
                entryId = entryId,
                testId = draft.testId,
                testNameSnapshot = draft.testName,
                categorySnapshot = draft.category,
                levelSnapshot = draft.level,
                departmentSnapshot = draft.department,
                catalogPricePaise = draft.catalogPricePaise,
                entryPricePaise = adjustedPrice,
                listPricePaise = draft.listPricePaise.coerceAtLeast(0L),
                updatedAt = now
            )
        }
        val resultByDraft = addedEngineResult.lineResults.associateBy { it.tempLineId }
        val newCommissionEntities = filteredDrafts.mapIndexed { idx, draft ->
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

        filteredDrafts.forEach { draft ->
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

        val addedNames = newTestEntities.map { it.testNameSnapshot }
        val addedTestNamesArr = JSONArray().apply {
            addedNames.forEach { put(it) }
        }
        val skippedTestNamesArr = JSONArray().apply {
            skippedNames.forEach { put(it) }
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
                    put("addedTests", newTestEntities.size)
                    put("skippedTests", skippedNames.size)
                    put("addedTestNames", addedTestNamesArr)
                    put("skippedTestNames", skippedTestNamesArr)
                    put("addedTotalPaise", addedEngineResult.totalOriginalPricePaise)
                    put("addedCommissionPaise", addedEngineResult.totalCommissionPaise)
                }.toString()
            )
        )
        request.priceAdjustment?.let { adj ->
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.PRICE_ADJUST,
                    entityType = "PATIENT_ENTRY",
                    entityId = entryId,
                    summary = "Price split on Serial #${existing.entry.serialNo} (${existing.entry.patientName}): List ${MoneyUtils.formatPaise(adj.listTotalPaise)} -> Received ${MoneyUtils.formatPaise(adj.receivedTotalPaise)} (${adj.allocationMode.name})",
                    snapshotJson = buildPriceAdjustSnapshotJson(
                        entryId = entryId,
                        serialNo = existing.entry.serialNo,
                        info = adj,
                        drafts = filteredDrafts,
                        commByDraftId = resultByDraft
                    )
                )
            )
        }

        val syncedAutoPayment = syncAutoPaymentInsideTx(
            entry = updatedEntry,
            doctor = doctor,
            settings = settings,
            preferredMethod = request.autoPayMethod,
            explicitPayNow = request.payCommissionNow,
            now = now,
            isNewEntry = false
        )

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
            autoPaidPaise = syncedAutoPayment?.amountPaise ?: 0L,
            autoPayment = syncedAutoPayment,
            addedTestNames = addedNames,
            skippedTestNames = skippedNames,
            targetSerialNo = existing.entry.serialNo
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
                listPricePaise = draft.listPricePaise.coerceAtLeast(0L),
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
                    summary = "Edited Serial #${entryEntity.serialNo} (${entryEntity.entryDate}) - ${entryEntity.patientName} (Comm ${MoneyUtils.formatPaise(existing.entry.totalCommissionPaise)} -> ${MoneyUtils.formatPaise(entryEntity.totalCommissionPaise)})",
                    snapshotJson = buildEntryEditSnapshotJson(
                        before = existing,
                        afterEntry = entryEntity,
                        afterTests = entryTestEntities,
                        afterCommissions = commissionEntities
                    )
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
        request.priceAdjustment?.let { adj ->
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.PRICE_ADJUST,
                    entityType = "PATIENT_ENTRY",
                    entityId = entryId,
                    summary = "Price split on Serial #${entryEntity.serialNo} (${entryEntity.patientName}): List ${MoneyUtils.formatPaise(adj.listTotalPaise)} -> Received ${MoneyUtils.formatPaise(adj.receivedTotalPaise)} (${adj.allocationMode.name})",
                    snapshotJson = buildPriceAdjustSnapshotJson(
                        entryId = entryId,
                        serialNo = entryEntity.serialNo,
                        info = adj,
                        drafts = request.tests,
                        commByDraftId = resultByDraft
                    )
                )
            )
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

        val syncedAutoPayment = syncAutoPaymentInsideTx(
            entry = entryEntity,
            doctor = doctor,
            settings = settings,
            preferredMethod = request.autoPayMethod,
            explicitPayNow = request.payCommissionNow,
            now = now,
            isNewEntry = existing == null
        )

        return EntrySaveResult(
            details = PatientEntryWithDetails(
                entry = entryEntity,
                tests = entryTestEntities,
                commissions = commissionEntities
            ),
            autoPaidPaise = syncedAutoPayment?.amountPaise ?: 0L,
            autoPayment = syncedAutoPayment
        )
    }

    private suspend fun syncAutoPaymentInsideTx(
        entry: PatientEntryEntity,
        doctor: DoctorEntity?,
        settings: CommissionSettingsEntity,
        preferredMethod: PaymentMethod?,
        explicitPayNow: Boolean?,
        now: Long,
        isNewEntry: Boolean
    ): PaymentEntity? {
        val existingPayments = paymentDao.getByEntryId(entry.id)
        val cls = PatientLedgerPlanner.classifyAutoPayments(existingPayments)
        val baseAutos = existingPayments
            .filter { it.source == PaymentSource.AUTO && !it.isReversal }
            .sortedBy { it.createdAt }
        val legacyAutoRevAndUndos = (cls.autoReversalIds + cls.autoUndoIds).toList()
        if (legacyAutoRevAndUndos.isNotEmpty()) {
            legacyAutoRevAndUndos.chunked(500).forEach { paymentDao.deleteByIds(it) }
        }

        val hadActiveAuto = cls.activeAutoEntryIds.contains(entry.id)
        val wantAuto = when {
            doctor == null || entry.totalCommissionPaise <= 0L -> false
            isNewEntry -> settings.autoPayOnEntrySave && (explicitPayNow ?: true)
            else -> explicitPayNow ?: hadActiveAuto
        }

        if (!wantAuto) {
            val baseIdsToDelete = baseAutos.map { it.id }
            if (baseIdsToDelete.isNotEmpty()) {
                baseIdsToDelete.chunked(500).forEach { paymentDao.deleteByIds(it) }
            }
            return null
        }

        val kept = baseAutos.firstOrNull()
        val extraIds = baseAutos.drop(1).map { it.id }
        if (extraIds.isNotEmpty()) {
            extraIds.chunked(500).forEach { paymentDao.deleteByIds(it) }
        }

        val targetMethod = preferredMethod ?: kept?.method ?: settings.autoPayMethod
        val targetRef = "AUTO #${entry.serialNo} ${entry.patientName}"
        val targetNotes = "Auto-paid on entry save (#${entry.serialNo})"

        return if (kept != null) {
            val updated = kept.copy(
                doctorId = doctor!!.id,
                paymentDate = entry.entryDate,
                amountPaise = entry.totalCommissionPaise,
                method = targetMethod,
                reference = targetRef,
                notes = targetNotes,
                isReversal = false,
                reversedPaymentId = null,
                entryId = entry.id,
                source = PaymentSource.AUTO,
                updatedAt = now
            )
            paymentDao.update(updated)
            updated
        } else {
            val newAuto = PaymentEntity(
                doctorId = doctor!!.id,
                paymentDate = entry.entryDate,
                amountPaise = entry.totalCommissionPaise,
                method = targetMethod,
                reference = targetRef,
                notes = targetNotes,
                isReversal = false,
                reversedPaymentId = null,
                entryId = entry.id,
                source = PaymentSource.AUTO,
                createdAt = now,
                updatedAt = now
            )
            paymentDao.insert(newAuto)
            newAuto
        }
    }

    private data class DeletedEntrySnapshotRecord(
        val details: PatientEntryWithDetails,
        val deletedAutoPayments: List<PaymentEntity>,
        val entryPayments: List<PaymentEntity>
    )

    suspend fun deletePatientEntry(entryId: String): DeleteEntryResult? {
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val outcome = deleteEntriesCoreInsideTx(listOf(entryId), now)
            val first = outcome.records.firstOrNull() ?: return@withTransaction null
            DeleteEntryResult(
                entryDate = first.details.entry.entryDate,
                deletedSerialNo = first.details.entry.serialNo,
                renumberedCount = outcome.totalRenumberedCount,
                auditLogId = outcome.auditLogIds.firstOrNull().orEmpty(),
                removedAutoPayment = first.deletedAutoPayments.isNotEmpty()
            )
        }
    }

    suspend fun deletePatientEntries(entryIds: List<String>): BatchDeleteEntriesResult {
        val distinctIds = entryIds.distinct()
        if (distinctIds.isEmpty()) {
            return BatchDeleteEntriesResult(0, 0, emptyList(), 0)
        }
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val outcome = deleteEntriesCoreInsideTx(distinctIds, now)
            BatchDeleteEntriesResult(
                deletedCount = outcome.records.size,
                totalRenumberedCount = outcome.totalRenumberedCount,
                auditLogIds = outcome.auditLogIds,
                removedAutoPaymentsCount = outcome.records.count { it.deletedAutoPayments.isNotEmpty() }
            )
        }
    }

    private data class DeleteBatchCoreOutcome(
        val records: List<DeletedEntrySnapshotRecord>,
        val totalRenumberedCount: Int,
        val auditLogIds: List<String>
    )

    private suspend fun deleteEntriesCoreInsideTx(
        entryIds: List<String>,
        now: Long
    ): DeleteBatchCoreOutcome {
        val records = mutableListOf<DeletedEntrySnapshotRecord>()
        for (entryId in entryIds) {
            val existing = entryDao.getWithDetailsById(entryId) ?: continue
            val monthKey = DateUtils.monthKeyOf(existing.entry.entryDate)
            if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                throw MonthLockedException(monthKey)
            }
            val entryPayments = paymentDao.getByEntryId(entryId)
            val cls = PatientLedgerPlanner.classifyAutoPayments(entryPayments)
            val deletedAutoPayments = entryPayments.filter { cls.isAutoRelated(it) }
            records += DeletedEntrySnapshotRecord(
                details = existing,
                deletedAutoPayments = deletedAutoPayments,
                entryPayments = entryPayments
            )
        }
        if (records.isEmpty()) {
            return DeleteBatchCoreOutcome(emptyList(), 0, emptyList())
        }

        val settings = getSettings()
        val allAutoIdsToDelete = records.flatMap { rec -> rec.deletedAutoPayments.map { it.id } }
        if (allAutoIdsToDelete.isNotEmpty()) {
            allAutoIdsToDelete.chunked(500).forEach { paymentDao.deleteByIds(it) }
        }

        records.forEach { rec ->
            entryDao.deleteEntryById(rec.details.entry.id)
        }

        val movedByDate = HashMap<String, Int>()
        var totalRenumbered = 0
        if (settings.renumberSerialsAfterDelete) {
            records.groupBy { it.details.entry.entryDate }.forEach { (entryDate, dateRecords) ->
                val deletedSerials = dateRecords.map { it.details.entry.serialNo }
                val moved = renumberAfterDeleteInsideTx(
                    entryDate = entryDate,
                    deletedSerials = deletedSerials,
                    now = now
                )
                movedByDate[entryDate] = moved
                totalRenumbered += moved
            }
        }

        val auditLogIds = ArrayList<String>(records.size)
        records.forEach { rec ->
            val existing = rec.details
            val deletedAutoPayments = rec.deletedAutoPayments
            val movedForDate = movedByDate[existing.entry.entryDate] ?: 0
            val snapshotJson = buildEntrySnapshotJson(
                details = existing,
                deletedAutoPayments = deletedAutoPayments,
                entryPayments = rec.entryPayments,
                wasRenumberedOnDelete = movedForDate > 0,
                renumberedMovedCount = movedForDate
            )
            val deletedAutoSum = deletedAutoPayments.sumOf { it.amountPaise }
            val autoSuffix = if (deletedAutoPayments.isNotEmpty()) {
                " + Auto-Pay Removed (${MoneyUtils.formatPaise(deletedAutoSum)})"
            } else {
                ""
            }
            val auditId = UUID.randomUUID().toString()
            auditDao.insert(
                AuditLogEntity(
                    id = auditId,
                    action = AuditAction.ENTRY_DELETE,
                    entityType = "PATIENT_ENTRY",
                    entityId = existing.entry.id,
                    summary = "Deleted Serial #${existing.entry.serialNo} (${existing.entry.entryDate}) - ${existing.entry.patientName} (${MoneyUtils.formatPaise(existing.entry.finalCollectedPaise)})$autoSuffix",
                    snapshotJson = snapshotJson,
                    createdAt = now,
                    updatedAt = now
                )
            )
            auditLogIds += auditId
        }

        return DeleteBatchCoreOutcome(
            records = records,
            totalRenumberedCount = totalRenumbered,
            auditLogIds = auditLogIds
        )
    }

    private data class ParsedDeletedEntrySnapshot(
        val entry: PatientEntryEntity,
        val tests: List<EntryTestEntity>,
        val commissions: List<EntryCommissionEntity>,
        val deletedAutoPayments: List<PaymentEntity>,
        val wasRenumberedOnDelete: Boolean
    )

    suspend fun restoreEntriesFromAuditSnapshots(auditLogIds: List<String>): UndoDeleteEntriesResult {
        val distinctIds = auditLogIds.distinct()
        if (distinctIds.isEmpty()) return UndoDeleteEntriesResult(0, emptyList())
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val logs = distinctIds.chunked(500).flatMap { auditDao.getByIds(it) }
                .filter { it.action == AuditAction.ENTRY_DELETE }
            if (logs.isEmpty()) return@withTransaction UndoDeleteEntriesResult(0, emptyList())

            val parsed = logs.mapNotNull { parseDeletedEntrySnapshot(it.snapshotJson, now) }
            if (parsed.isEmpty()) return@withTransaction UndoDeleteEntriesResult(0, emptyList())

            for (snap in parsed) {
                val monthKey = DateUtils.monthKeyOf(snap.entry.entryDate)
                if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                    throw MonthLockedException(monthKey)
                }
            }

            val restoredSerials = mutableListOf<Int>()
            var restoredCount = 0

            val grouped = parsed.groupBy { it.entry.entryDate }
            for ((entryDate, dateSnapshots) in grouped) {
                val sortedSnapshots = dateSnapshots.sortedBy { it.entry.serialNo }
                var shiftedUpAny = false
                for (snap in sortedSnapshots) {
                    if (entryDao.getWithDetailsById(snap.entry.id) != null) {
                        continue
                    }
                    val existingSerials = entryDao.getSerialsForDate(entryDate)
                    val desiredSerial = snap.entry.serialNo.coerceAtLeast(1)
                    val targetSerial = if (snap.wasRenumberedOnDelete && existingSerials.contains(desiredSerial)) {
                        shiftSerialsUpFromInsideTx(entryDate, desiredSerial, now)
                        shiftedUpAny = true
                        desiredSerial
                    } else if (!existingSerials.contains(desiredSerial)) {
                        desiredSerial
                    } else {
                        SerialManager.nextAvailableSerial(existingSerials)
                    }

                    val restoredEntry = snap.entry.copy(
                        serialNo = targetSerial,
                        updatedAt = now
                    )
                    entryDao.insertEntry(restoredEntry)
                    if (snap.tests.isNotEmpty()) {
                        entryDao.insertEntryTests(snap.tests.map { it.copy(updatedAt = now) })
                    }
                    if (snap.commissions.isNotEmpty()) {
                        entryDao.insertEntryCommissions(snap.commissions.map { it.copy(updatedAt = now) })
                    }

                    val serialRegex = Regex("#${snap.entry.serialNo}\\b")
                    snap.deletedAutoPayments.forEach { pay ->
                        val doctorExists = doctorDao.getById(pay.doctorId) != null
                        if (doctorExists && paymentDao.getById(pay.id) == null) {
                            val updatedRef = if (targetSerial != snap.entry.serialNo) {
                                pay.reference.replace(serialRegex, "#$targetSerial")
                            } else {
                                pay.reference
                            }
                            val updatedNotes = if (targetSerial != snap.entry.serialNo) {
                                pay.notes.replace(serialRegex, "#$targetSerial")
                            } else {
                                pay.notes
                            }
                            paymentDao.insert(
                                pay.copy(
                                    reference = updatedRef,
                                    notes = updatedNotes,
                                    updatedAt = now
                                )
                            )
                        }
                    }

                    auditDao.insert(
                        AuditLogEntity(
                            action = AuditAction.ENTRY_RESTORE,
                            entityType = "PATIENT_ENTRY",
                            entityId = restoredEntry.id,
                            summary = "Restored Serial #${restoredEntry.serialNo} (${restoredEntry.entryDate}) - ${restoredEntry.patientName}",
                            snapshotJson = JSONObject().apply {
                                put("restoredEntryId", restoredEntry.id)
                                put("entryDate", restoredEntry.entryDate)
                                put("originalSerialNo", snap.entry.serialNo)
                                put("restoredSerialNo", targetSerial)
                                put("shiftedSerialsUp", shiftedUpAny)
                            }.toString(),
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    restoredSerials += targetSerial
                    restoredCount++
                }

                val maxSerial = entryDao.getSerialsForDate(entryDate).maxOrNull() ?: 0
                val existingCounter = serialCounterDao.getForDate(entryDate)
                if (existingCounter != null || maxSerial > 0) {
                    serialCounterDao.upsert(
                        SerialCounterEntity(
                            id = existingCounter?.id ?: UUID.randomUUID().toString(),
                            entryDate = entryDate,
                            highestSerial = maxSerial,
                            updatedAt = now
                        )
                    )
                }
            }

            UndoDeleteEntriesResult(
                restoredCount = restoredCount,
                restoredSerials = restoredSerials
            )
        }
    }

    private suspend fun shiftSerialsUpFromInsideTx(
        entryDate: String,
        fromSerial: Int,
        now: Long
    ) {
        val toShift = entryDao.getEntriesByDateAscending(entryDate)
            .filter { it.serialNo >= fromSerial }
            .sortedByDescending { it.serialNo }
        toShift.forEach { entry ->
            val oldSerial = entry.serialNo
            val newSerial = oldSerial + 1
            entryDao.updateEntry(
                entry.copy(
                    serialNo = newSerial,
                    updatedAt = now
                )
            )
            val entryPayments = paymentDao.getByEntryId(entry.id)
            val autoIds = PatientLedgerPlanner.collectEntryAutoPaymentIds(entryPayments)
            val oldSerialRegex = Regex("#$oldSerial\\b")
            entryPayments.forEach { pay ->
                if (pay.source == PaymentSource.AUTO ||
                    pay.source == PaymentSource.REVERSAL_UNDO ||
                    autoIds.contains(pay.id)
                ) {
                    val updatedRef = pay.reference.replace(oldSerialRegex, "#$newSerial")
                    if (updatedRef != pay.reference) {
                        paymentDao.updatePaymentReference(pay.id, updatedRef, now)
                    }
                }
            }
        }
    }

    private fun parseDeletedEntrySnapshot(
        snapshotJson: String,
        now: Long
    ): ParsedDeletedEntrySnapshot? {
        return runCatching {
            val root = JSONObject(snapshotJson)
            val entryId = root.optString("id").takeIf { it.isNotBlank() } ?: return null
            val entryDate = root.optString("entryDate").takeIf { it.isNotBlank() } ?: return null
            val serialNo = root.optInt("serialNo", 1)
            val patientName = root.optString("patientName").takeIf { it.isNotBlank() } ?: return null
            val patientAge = if (root.isNull("patientAge")) null else root.optInt("patientAge")
            val patientGender = runCatching {
                Gender.valueOf(root.optString("patientGender", Gender.OTHER.name))
            }.getOrDefault(Gender.OTHER)
            val patientMobile = root.optString("patientMobile", "")
            val doctorId = if (root.isNull("doctorId")) null else root.optString("doctorId").takeIf { it.isNotBlank() }
            val doctorNameSnapshot = root.optString("doctorNameSnapshot", "Self / No Doctor")
            val totalOriginalPricePaise = root.optLong("totalOriginalPricePaise", 0L)
            val discountPaise = root.optLong("discountPaise", 0L)
            val finalCollectedPaise = root.optLong("finalCollectedPaise", 0L)
            val totalCommissionPaise = root.optLong("totalCommissionPaise", 0L)
            val manualOverrideType = runCatching {
                CommissionRateType.valueOf(root.optString("manualOverrideType", CommissionRateType.NONE.name))
            }.getOrDefault(CommissionRateType.NONE)
            val manualOverrideValue = root.optLong("manualOverrideValue", 0L)
            val notes = root.optString("notes", "")
            val createdAt = root.optLong("createdAt", now)

            val entry = PatientEntryEntity(
                id = entryId,
                entryDate = entryDate,
                serialNo = serialNo,
                patientName = patientName,
                patientAge = patientAge,
                patientGender = patientGender,
                patientMobile = patientMobile,
                doctorId = doctorId,
                doctorNameSnapshot = doctorNameSnapshot,
                totalOriginalPricePaise = totalOriginalPricePaise,
                discountPaise = discountPaise,
                finalCollectedPaise = finalCollectedPaise,
                totalCommissionPaise = totalCommissionPaise,
                manualOverrideType = manualOverrideType,
                manualOverrideValue = manualOverrideValue,
                notes = notes,
                createdAt = createdAt,
                updatedAt = now
            )

            val testsArr = root.optJSONArray("tests") ?: JSONArray()
            val tests = buildList {
                for (i in 0 until testsArr.length()) {
                    val t = testsArr.getJSONObject(i)
                    val tid = t.optString("id").takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    val catTestId = if (t.isNull("testId")) null else t.optString("testId").takeIf { it.isNotBlank() }
                    val dept = runCatching {
                        TestDepartment.valueOf(t.optString("departmentSnapshot", TestDepartment.USG.name))
                    }.getOrDefault(TestDepartment.USG)
                    val lvl = runCatching {
                        TestLevel.valueOf(t.optString("levelSnapshot", TestLevel.NORMAL.name))
                    }.getOrDefault(TestLevel.NORMAL)
                    val ep = t.optLong("entryPricePaise", 0L)
                    add(
                        EntryTestEntity(
                            id = tid,
                            entryId = entryId,
                            testId = catTestId,
                            testNameSnapshot = t.optString("testNameSnapshot", "Test"),
                            categorySnapshot = t.optString("categorySnapshot", ""),
                            levelSnapshot = lvl,
                            departmentSnapshot = dept,
                            catalogPricePaise = t.optLong("catalogPricePaise", 0L),
                            entryPricePaise = ep,
                            listPricePaise = t.optLong("listPricePaise", ep),
                            updatedAt = now
                        )
                    )
                }
            }

            val commArr = root.optJSONArray("commissions") ?: JSONArray()
            val commissions = buildList {
                for (i in 0 until commArr.length()) {
                    val c = commArr.getJSONObject(i)
                    val cid = c.optString("id").takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
                    val cDocId = if (c.has("doctorId") && !c.isNull("doctorId")) {
                        c.optString("doctorId").takeIf { it.isNotBlank() }
                    } else {
                        doctorId
                    }
                    val sourceRule = runCatching {
                        CommissionRuleSource.valueOf(c.optString("sourceRule", CommissionRuleSource.GLOBAL_DEFAULT.name))
                    }.getOrDefault(CommissionRuleSource.GLOBAL_DEFAULT)
                    val rateType = runCatching {
                        CommissionRateType.valueOf(c.optString("rateType", CommissionRateType.NONE.name))
                    }.getOrDefault(CommissionRateType.NONE)
                    val commSource = runCatching {
                        CommissionSource.valueOf(c.optString("commissionSource", CommissionSource.AUTO.name))
                    }.getOrDefault(CommissionSource.AUTO)
                    add(
                        EntryCommissionEntity(
                            id = cid,
                            entryId = entryId,
                            entryTestId = c.optString("entryTestId", ""),
                            doctorId = cDocId,
                            sourceRule = sourceRule,
                            rateType = rateType,
                            rateValue = c.optLong("rateValue", 0L),
                            basePricePaise = c.optLong("basePricePaise", 0L),
                            commissionPaise = c.optLong("commissionPaise", 0L),
                            updatedAt = now,
                            commissionSource = commSource
                        )
                    )
                }
            }

            val delPayArr = root.optJSONArray("deletedAutoPayments") ?: JSONArray()
            val deletedAutoPayments = buildList {
                for (i in 0 until delPayArr.length()) {
                    val p = delPayArr.getJSONObject(i)
                    val pid = p.optString("paymentId").takeIf { it.isNotBlank() } ?: continue
                    val pDocId = p.optString("doctorId").takeIf { it.isNotBlank() } ?: doctorId ?: continue
                    val method = runCatching {
                        PaymentMethod.valueOf(p.optString("method", PaymentMethod.CASH.name))
                    }.getOrDefault(PaymentMethod.CASH)
                    val source = runCatching {
                        PaymentSource.valueOf(p.optString("source", PaymentSource.AUTO.name))
                    }.getOrDefault(PaymentSource.AUTO)
                    val revId = if (p.has("reversedPaymentId") && !p.isNull("reversedPaymentId")) {
                        p.optString("reversedPaymentId").takeIf { it.isNotBlank() }
                    } else null
                    val linkedId = if (p.has("linkedPaymentId") && !p.isNull("linkedPaymentId")) {
                        p.optString("linkedPaymentId").takeIf { it.isNotBlank() }
                    } else null
                    add(
                        PaymentEntity(
                            id = pid,
                            doctorId = pDocId,
                            paymentDate = p.optString("paymentDate", entryDate),
                            amountPaise = p.optLong("amountPaise", 0L),
                            method = method,
                            reference = p.optString("reference", ""),
                            notes = p.optString("notes", ""),
                            isReversal = p.optBoolean("isReversal", false),
                            reversedPaymentId = revId,
                            linkedPaymentId = linkedId,
                            entryId = if (p.isNull("entryId")) entryId else p.optString("entryId", entryId),
                            source = source,
                            createdAt = p.optLong("createdAt", now),
                            updatedAt = now
                        )
                    )
                }
            }

            val wasRenumbered = root.optBoolean("wasRenumberedOnDelete", false)
            ParsedDeletedEntrySnapshot(
                entry = entry,
                tests = tests,
                commissions = commissions,
                deletedAutoPayments = deletedAutoPayments,
                wasRenumberedOnDelete = wasRenumbered
            )
        }.getOrNull()
    }

    private suspend fun renumberAfterDeleteInsideTx(
        entryDate: String,
        deletedSerials: List<Int>,
        now: Long
    ): Int {
        if (deletedSerials.isEmpty()) return 0
        val remaining = entryDao.getEntriesByDateAscending(entryDate)
        var movedCount = 0
        remaining.forEach { entry ->
            val shift = deletedSerials.count { it < entry.serialNo }
            if (shift > 0) {
                val oldSerial = entry.serialNo
                val newSerial = oldSerial - shift
                entryDao.updateEntry(
                    entry.copy(
                        serialNo = newSerial,
                        updatedAt = now
                    )
                )
                val entryPayments = paymentDao.getByEntryId(entry.id)
                val autoIds = PatientLedgerPlanner.collectEntryAutoPaymentIds(entryPayments)
                val oldSerialRegex = Regex("#$oldSerial\\b")
                entryPayments.forEach { pay ->
                    if (pay.source == PaymentSource.AUTO ||
                        pay.source == PaymentSource.REVERSAL_UNDO ||
                        autoIds.contains(pay.id)
                    ) {
                        val updatedRef = pay.reference.replace(oldSerialRegex, "#$newSerial")
                        if (updatedRef != pay.reference) {
                            paymentDao.updatePaymentReference(pay.id, updatedRef, now)
                        }
                    }
                }
                movedCount++
            }
        }
        val newMaxSerial = remaining.maxOfOrNull { entry ->
            val shift = deletedSerials.count { it < entry.serialNo }
            entry.serialNo - shift
        } ?: 0
        val existingCounter = serialCounterDao.getForDate(entryDate)
        if (existingCounter != null || newMaxSerial > 0) {
            serialCounterDao.upsert(
                SerialCounterEntity(
                    id = existingCounter?.id ?: UUID.randomUUID().toString(),
                    entryDate = entryDate,
                    highestSerial = newMaxSerial,
                    updatedAt = now
                )
            )
        }
        if (movedCount > 0) {
            val deletedLabel = deletedSerials.sorted().joinToString(", ") { "#$it" }
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.SERIAL_RENUMBER,
                    entityType = "SERIAL_COUNTER",
                    entityId = entryDate,
                    summary = "Renumbered $movedCount entr${if (movedCount == 1) "y" else "ies"} on $entryDate after deleting $deletedLabel",
                    snapshotJson = JSONObject().apply {
                        put("entryDate", entryDate)
                        put("deletedSerials", JSONArray().apply { deletedSerials.sorted().forEach { put(it) } })
                        put("movedCount", movedCount)
                        put("newMaxSerial", newMaxSerial)
                    }.toString(),
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        return movedCount
    }

    suspend fun saveDoctor(doctor: DoctorEntity) {
        val now = System.currentTimeMillis()
        val toSave = doctor.copy(name = doctor.name.trim(), updatedAt = now)
        db.withTransaction {
            val prev = doctorDao.getById(toSave.id)
            if (prev != null) {
                doctorDao.update(toSave)
            } else {
                doctorDao.upsert(toSave)
            }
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
        doctorDao.update(doc.copy(isActive = !doc.isActive, updatedAt = System.currentTimeMillis()))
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
            if (prev != null) {
                testDao.update(toSave)
            } else {
                testDao.upsert(toSave)
            }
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
                    doctorDao.update(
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
        val payments = paymentDao.getAll().filter { it.doctorId == doctorId }
        return PatientLedgerPlanner.computeDoctorPendingPaise(
            openingBalancePaise = doctor.openingBalancePaise,
            docEntries = entries,
            docPayments = payments
        )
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
            val allPayments = paymentDao.getAll()
            val cls = PatientLedgerPlanner.classifyAutoPayments(allPayments)
            val original = allPayments.firstOrNull { it.id == originalPaymentId }
                ?: throw IllegalArgumentException("Original payment not found")
            require(!cls.isAutoRelated(original) && original.source == PaymentSource.MANUAL) {
                "AUTO payments follow the entry and cannot be reversed"
            }
            require(!original.isReversal && original.amountPaise > 0L) {
                "Cannot reverse a reversal row"
            }
            val alreadyReversed = allPayments.any { it.reversedPaymentId == originalPaymentId }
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

    suspend fun undoReversal(
        reversalPaymentId: String,
        undoDate: String = DateUtils.todayIso()
    ): PaymentEntity {
        val undoMonthKey = DateUtils.monthKeyOf(undoDate)
        return db.withTransaction {
            if (lockedMonthDao.getByMonthKey(undoMonthKey) != null) {
                throw MonthLockedException(undoMonthKey)
            }
            val allPayments = paymentDao.getAll()
            val cls = PatientLedgerPlanner.classifyAutoPayments(allPayments)
            val reversal = allPayments.firstOrNull { it.id == reversalPaymentId }
                ?: throw IllegalArgumentException("Reversal payment not found")
            val reversalMonthKey = DateUtils.monthKeyOf(reversal.paymentDate)
            if (lockedMonthDao.getByMonthKey(reversalMonthKey) != null) {
                throw MonthLockedException(reversalMonthKey)
            }
            require(!cls.isAutoRelated(reversal) && reversal.source == PaymentSource.MANUAL) {
                "Only manual reversals can be undone"
            }
            require(reversal.isReversal && reversal.amountPaise < 0L) {
                "Only reversal rows can be undone"
            }
            val existingUndos = paymentDao.getUndosForReversalCount(reversal.id)
            require(existingUndos == 0) { "This reversal has already been undone" }

            val now = System.currentTimeMillis()
            val positiveAmount = -reversal.amountPaise
            val doctor = doctorDao.getById(reversal.doctorId)
            val undoPayment = PaymentEntity(
                doctorId = reversal.doctorId,
                paymentDate = undoDate,
                amountPaise = positiveAmount,
                method = reversal.method,
                reference = if (reversal.reference.isNotBlank()) {
                    "UNDO-${reversal.reference}"
                } else {
                    "UNDO REVERSAL"
                },
                notes = "Undo reversal (${reversal.paymentDate}): ${reversal.notes}".trim(),
                isReversal = false,
                reversedPaymentId = null,
                entryId = reversal.entryId,
                source = PaymentSource.REVERSAL_UNDO,
                createdAt = now,
                updatedAt = now,
                linkedPaymentId = reversal.id
            )
            paymentDao.insert(undoPayment)
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.REVERSAL_UNDO,
                    entityType = "PAYMENT",
                    entityId = undoPayment.id,
                    summary = "Undid reversal ${MoneyUtils.formatPaise(positiveAmount)} for ${doctor?.name ?: reversal.doctorId} (original rev ${reversal.paymentDate})",
                    snapshotJson = JSONObject().apply {
                        put("undoPaymentId", undoPayment.id)
                        put("linkedReversalId", reversal.id)
                        put("doctorId", reversal.doctorId)
                        put("amountPaise", positiveAmount)
                        put("undoDate", undoDate)
                        put("entryId", reversal.entryId ?: JSONObject.NULL)
                    }.toString(),
                    createdAt = now,
                    updatedAt = now
                )
            )
            undoPayment
        }
    }

    suspend fun deleteManualPayment(paymentId: String): DeletePaymentResult {
        return db.withTransaction {
            val allPayments = paymentDao.getAll()
            val cls = PatientLedgerPlanner.classifyAutoPayments(allPayments)
            val target = allPayments.firstOrNull { it.id == paymentId }
                ?: throw IllegalArgumentException("Payment not found")
            require(!cls.isAutoRelated(target)) {
                "AUTO payments follow their entry and cannot be deleted manually"
            }
            val toDelete = PatientLedgerPlanner.findLinkedPaymentsForManualDelete(target, allPayments)
            require(toDelete.isNotEmpty()) { "Payment cannot be deleted" }

            toDelete.forEach { p ->
                val mk = DateUtils.monthKeyOf(p.paymentDate)
                if (lockedMonthDao.getByMonthKey(mk) != null) {
                    throw MonthLockedException(mk)
                }
            }

            val idsToDelete = toDelete.map { it.id }
            idsToDelete.chunked(500).forEach { paymentDao.deleteByIds(it) }

            val doctor = doctorDao.getById(target.doctorId)
            val remainingDocPayments = allPayments.filter {
                it.doctorId == target.doctorId && !idsToDelete.contains(it.id)
            }
            val docEntries = entryDao.getAllEntries().filter { it.doctorId == target.doctorId }
            val updatedPending = if (doctor != null) {
                PatientLedgerPlanner.computeDoctorPendingPaise(
                    openingBalancePaise = doctor.openingBalancePaise,
                    docEntries = docEntries,
                    docPayments = remainingDocPayments
                )
            } else {
                0L
            }

            val linkedCount = (toDelete.size - 1).coerceAtLeast(0)
            val snapshot = JSONObject().apply {
                put("primaryPaymentId", target.id)
                put("doctorId", target.doctorId)
                put("doctorName", doctor?.name ?: target.doctorId)
                put("deletedCount", toDelete.size)
                put("updatedPendingPaise", updatedPending)
                put("deletedPayments", JSONArray().apply {
                    toDelete.forEach { p ->
                        put(JSONObject().apply {
                            put("id", p.id)
                            put("paymentDate", p.paymentDate)
                            put("amountPaise", p.amountPaise)
                            put("method", p.method.name)
                            put("reference", p.reference)
                            put("notes", p.notes)
                            put("source", p.source.name)
                            put("isReversal", p.isReversal)
                            put("reversedPaymentId", p.reversedPaymentId ?: JSONObject.NULL)
                            put("linkedPaymentId", p.linkedPaymentId ?: JSONObject.NULL)
                            put("entryId", p.entryId ?: JSONObject.NULL)
                        })
                    }
                })
            }.toString()

            val linkedNote = if (linkedCount > 0) " (+$linkedCount linked row${if (linkedCount == 1) "" else "s"})" else ""
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.PAYMENT_DELETE,
                    entityType = "PAYMENT",
                    entityId = target.id,
                    summary = "Deleted payment ${MoneyUtils.formatPaise(target.amountPaise)} for ${doctor?.name ?: target.doctorId} (${target.paymentDate})$linkedNote",
                    snapshotJson = snapshot
                )
            )

            DeletePaymentResult(
                deletedPayment = target,
                deletedLinkedCount = linkedCount,
                doctorName = doctor?.name ?: "Doctor",
                updatedPendingPaise = updatedPending
            )
        }
    }

    suspend fun getNormalizeAutoPaymentsPreview(): NormalizeAutoPreview = withContext(Dispatchers.IO) {
        val doctors = doctorDao.getAll()
        val entries = entryDao.getAllEntries()
        val payments = paymentDao.getAll()
        val lockedKeys = lockedMonthDao.getAll().mapTo(HashSet()) { it.monthKey }
        AutoPaymentNormalizer.buildPreview(
            doctors = doctors,
            entries = entries,
            payments = payments,
            lockedMonthKeys = lockedKeys
        )
    }

    suspend fun normalizeAutoPaymentsAtomic(): NormalizeAutoResult {
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val doctors = doctorDao.getAll()
            val entries = entryDao.getAllEntries()
            val payments = paymentDao.getAll()
            val settings = getSettings()
            val lockedKeys = lockedMonthDao.getAll().mapTo(HashSet()) { it.monthKey }

            val preview = AutoPaymentNormalizer.buildPreview(
                doctors = doctors,
                entries = entries,
                payments = payments,
                lockedMonthKeys = lockedKeys
            )

            val allDeleteIds = LinkedHashSet<String>(preview.standaloneDeletePaymentIds)
            preview.entryPlans.forEach { plan ->
                allDeleteIds.addAll(plan.deletePaymentIds)
            }
            if (allDeleteIds.isNotEmpty()) {
                allDeleteIds.toList().chunked(500).forEach { paymentDao.deleteByIds(it) }
            }

            preview.entryPlans.forEach { plan ->
                val targetAmount = plan.newAmountPaise
                val keep = plan.keepPayment
                val docId = plan.entry.doctorId
                if (targetAmount != null) {
                    if (keep != null) {
                        paymentDao.update(
                            keep.copy(
                                doctorId = docId ?: keep.doctorId,
                                paymentDate = plan.entry.entryDate,
                                amountPaise = targetAmount,
                                reference = plan.newReference,
                                notes = "Normalized AUTO payment (#${plan.entry.serialNo})",
                                isReversal = false,
                                reversedPaymentId = null,
                                entryId = plan.entry.id,
                                source = PaymentSource.AUTO,
                                updatedAt = now
                            )
                        )
                    } else if (docId != null) {
                        paymentDao.insert(
                            PaymentEntity(
                                doctorId = docId,
                                paymentDate = plan.entry.entryDate,
                                amountPaise = targetAmount,
                                method = settings.autoPayMethod,
                                reference = plan.newReference,
                                notes = "Normalized AUTO payment (#${plan.entry.serialNo})",
                                isReversal = false,
                                reversedPaymentId = null,
                                entryId = plan.entry.id,
                                source = PaymentSource.AUTO,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                }
            }

            val updatedPayments = paymentDao.getAll()
            val entriesByDoc = entries.groupBy { it.doctorId }
            val updatedPaymentsByDoc = updatedPayments.groupBy { it.doctorId }
            val updatedTotalPending = doctors.sumOf { doc ->
                PatientLedgerPlanner.computeDoctorPendingPaise(
                    openingBalancePaise = doc.openingBalancePaise,
                    docEntries = entriesByDoc[doc.id].orEmpty(),
                    docPayments = updatedPaymentsByDoc[doc.id].orEmpty()
                )
            }

            val fixedCount = preview.autoPaymentsToFixCount
            val removedCount = preview.orphanAutoToRemoveCount + preview.oldAutoReversalsToRemoveCount
            if (preview.hasAnyActionable || preview.lockedSkipped.isNotEmpty()) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.AUTO_NORMALIZE,
                        entityType = "LEDGER",
                        entityId = "auto_normalize_$now",
                        summary = "Normalized AUTO payments: $fixedCount fixed, $removedCount removed, pending now ${MoneyUtils.formatPaise(updatedTotalPending)}",
                        snapshotJson = JSONObject().apply {
                            put("fixedCount", fixedCount)
                            put("removedOrphanAutoCount", preview.orphanAutoToRemoveCount)
                            put("removedOldAutoReversalCount", preview.oldAutoReversalsToRemoveCount)
                            put("removedTotalCount", removedCount)
                            put("skippedLockedCount", preview.lockedSkipped.size)
                            put("pendingBeforePaise", preview.totalPendingBeforePaise)
                            put("pendingAfterPaise", updatedTotalPending)
                            put("doctorDeltas", JSONArray().apply {
                                preview.doctorDeltas.forEach { d ->
                                    put(JSONObject().apply {
                                        put("doctorId", d.doctor.id)
                                        put("doctorName", d.doctor.name)
                                        put("pendingBeforePaise", d.pendingBeforePaise)
                                        put("pendingAfterPaise", d.pendingAfterPaise)
                                    })
                                }
                            })
                        }.toString(),
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }

            NormalizeAutoResult(
                fixedCount = fixedCount,
                removedCount = removedCount,
                skippedLockedCount = preview.lockedSkipped.size,
                updatedTotalPendingPaise = updatedTotalPending
            )
        }
    }

    suspend fun fixLedgerItemsAtomic(
        requests: List<LedgerFixRequest>,
        scopeDoctorId: String? = null
    ): LedgerFixResult {
        if (requests.isEmpty()) {
            val pending = if (scopeDoctorId != null) {
                getDoctorPendingPaise(scopeDoctorId)
            } else {
                0L
            }
            return LedgerFixResult(0, 0, 0, pending)
        }
        return db.withTransaction {
            val now = System.currentTimeMillis()
            val lockedKeys = lockedMonthDao.getAll().mapTo(HashSet()) { it.monthKey }
            val existingEntryIds = entryDao.getAllEntries().mapTo(HashSet()) { it.id }
            val allPayments = paymentDao.getAll()
            val reversedIds = allPayments.mapNotNullTo(HashSet()) { it.reversedPaymentId }

            var fixedCount = 0
            var skippedLocked = 0
            var skippedClean = 0
            val insertedIds = mutableListOf<String>()

            for (req in requests) {
                when (req) {
                    is LedgerFixRequest.FixEntryMismatch -> {
                        // PART 3: AUTO payments always match entry; mismatches removed from Check Ledger
                        skippedClean++
                    }

                    is LedgerFixRequest.ReverseOrphanPayment -> {
                        val orig = paymentDao.getById(req.paymentId)
                        if (orig == null ||
                            orig.source != PaymentSource.MANUAL ||
                            orig.isReversal ||
                            orig.amountPaise <= 0L
                        ) {
                            skippedClean++
                            continue
                        }
                        val eId = orig.entryId
                        if (eId == null || existingEntryIds.contains(eId) || reversedIds.contains(orig.id)) {
                            skippedClean++
                            continue
                        }
                        val orphanPayments = paymentDao.getByEntryId(eId)
                            .filter { it.source == PaymentSource.MANUAL }
                        val remainingNet = orphanPayments.sumOf { it.amountPaise }
                        if (remainingNet == 0L) {
                            skippedClean++
                            continue
                        }
                        val monthKey = DateUtils.monthKeyOf(orig.paymentDate)
                        if (lockedKeys.contains(monthKey)) {
                            skippedLocked++
                            continue
                        }
                        val targetInfo = PatientLedgerPlanner.resolvePaymentTargetInfo(orig, emptyMap())
                        val serialLabel = targetInfo.serialNo?.let { "#$it" } ?: orig.reference.ifBlank { "deleted entry" }
                        val rev = PaymentEntity(
                            doctorId = orig.doctorId,
                            paymentDate = orig.paymentDate,
                            amountPaise = -orig.amountPaise,
                            method = orig.method,
                            reference = "REV-${orig.reference}".trimEnd('-'),
                            notes = "Ledger Check Fix: reversed manual payment for deleted entry ($serialLabel)",
                            isReversal = true,
                            reversedPaymentId = orig.id,
                            entryId = orig.entryId,
                            source = PaymentSource.MANUAL,
                            createdAt = now,
                            updatedAt = now
                        )
                        paymentDao.insert(rev)
                        reversedIds.add(orig.id)
                        insertedIds.add(rev.id)
                        fixedCount++
                    }
                }
            }

            val allEntries = entryDao.getAllEntries()
            val refreshedPayments = paymentDao.getAll()
            val updatedPending = if (scopeDoctorId != null) {
                val doc = doctorDao.getById(scopeDoctorId)
                if (doc == null) {
                    0L
                } else {
                    PatientLedgerPlanner.computeDoctorPendingPaise(
                        openingBalancePaise = doc.openingBalancePaise,
                        docEntries = allEntries.filter { it.doctorId == scopeDoctorId },
                        docPayments = refreshedPayments.filter { it.doctorId == scopeDoctorId }
                    )
                }
            } else {
                val allDocs = doctorDao.getAll()
                val entriesByDoc = allEntries.groupBy { it.doctorId }
                val paymentsByDoc = refreshedPayments.groupBy { it.doctorId }
                allDocs.sumOf { d ->
                    PatientLedgerPlanner.computeDoctorPendingPaise(
                        openingBalancePaise = d.openingBalancePaise,
                        docEntries = entriesByDoc[d.id].orEmpty(),
                        docPayments = paymentsByDoc[d.id].orEmpty()
                    ).coerceAtLeast(0L)
                }
            }

            if (fixedCount > 0) {
                val statusLabel = MoneyUtils.formatPendingOrOverpaid(updatedPending, compact = true)
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.LEDGER_FIX,
                        entityType = "LEDGER",
                        entityId = scopeDoctorId ?: "ALL_DOCTORS",
                        summary = "Check Ledger fixed $fixedCount item(s); $statusLabel",
                        snapshotJson = JSONObject().apply {
                            put("fixedCount", fixedCount)
                            put("skippedLocked", skippedLocked)
                            put("skippedAlreadyClean", skippedClean)
                            put("insertedPaymentIdsCount", insertedIds.size)
                            put("updatedPendingPaise", updatedPending)
                        }.toString(),
                        createdAt = now
                    )
                )
            }

            LedgerFixResult(
                fixedCount = fixedCount,
                skippedLockedCount = skippedLocked,
                skippedAlreadyCleanCount = skippedClean,
                updatedPendingPaise = updatedPending
            )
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

    private fun buildEntryEditSnapshotJson(
        before: PatientEntryWithDetails,
        afterEntry: PatientEntryEntity,
        afterTests: List<EntryTestEntity>,
        afterCommissions: List<EntryCommissionEntity>
    ): String {
        val root = JSONObject(buildEntrySnapshotJson(before))
        root.put("oldTotalOriginalPricePaise", before.entry.totalOriginalPricePaise)
        root.put("newTotalOriginalPricePaise", afterEntry.totalOriginalPricePaise)
        root.put("oldFinalCollectedPaise", before.entry.finalCollectedPaise)
        root.put("newFinalCollectedPaise", afterEntry.finalCollectedPaise)
        root.put("oldTotalCommissionPaise", before.entry.totalCommissionPaise)
        root.put("newTotalCommissionPaise", afterEntry.totalCommissionPaise)

        val beforeCommByTestId = before.commissions.associateBy { it.entryTestId }
        val afterCommByTestId = afterCommissions.associateBy { it.entryTestId }
        val unmatchedBefore = before.tests.toMutableList()
        val changesArr = JSONArray()
        afterTests.forEach { newT ->
            val oldMatchIdx = unmatchedBefore.indexOfFirst { oldT ->
                (newT.testId != null && oldT.testId == newT.testId) ||
                    oldT.testNameSnapshot.equals(newT.testNameSnapshot, ignoreCase = true)
            }
            val oldT = if (oldMatchIdx >= 0) unmatchedBefore.removeAt(oldMatchIdx) else null
            val oldComm = oldT?.let { beforeCommByTestId[it.id] }
            val newComm = afterCommByTestId[newT.id]
            changesArr.put(JSONObject().apply {
                put("testName", newT.testNameSnapshot)
                put("status", if (oldT == null) "ADDED" else "KEPT_OR_EDITED")
                put("oldPricePaise", oldT?.entryPricePaise ?: 0L)
                put("newPricePaise", newT.entryPricePaise)
                put("oldCommissionPaise", oldComm?.commissionPaise ?: 0L)
                put("newCommissionPaise", newComm?.commissionPaise ?: 0L)
                put("commissionSource", newComm?.commissionSource?.name ?: CommissionSource.AUTO.name)
            })
        }
        unmatchedBefore.forEach { removedT ->
            val oldComm = beforeCommByTestId[removedT.id]
            changesArr.put(JSONObject().apply {
                put("testName", removedT.testNameSnapshot)
                put("status", "REMOVED")
                put("oldPricePaise", removedT.entryPricePaise)
                put("newPricePaise", 0L)
                put("oldCommissionPaise", oldComm?.commissionPaise ?: 0L)
                put("newCommissionPaise", 0L)
                put("commissionSource", oldComm?.commissionSource?.name ?: CommissionSource.AUTO.name)
            })
        }
        root.put("testChanges", changesArr)
        return root.toString()
    }

    private fun buildEntrySnapshotJson(
        details: PatientEntryWithDetails,
        deletedAutoPayments: List<PaymentEntity> = emptyList(),
        entryPayments: List<PaymentEntity> = emptyList(),
        wasRenumberedOnDelete: Boolean = false,
        renumberedMovedCount: Int = 0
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
        root.put("notes", e.notes)
        root.put("createdAt", e.createdAt)
        root.put("wasRenumberedOnDelete", wasRenumberedOnDelete)
        root.put("renumberedMovedCount", renumberedMovedCount)
        val testsArr = JSONArray()
        details.tests.forEach { t ->
            testsArr.put(JSONObject().apply {
                put("id", t.id)
                put("testId", t.testId ?: JSONObject.NULL)
                put("testNameSnapshot", t.testNameSnapshot)
                put("categorySnapshot", t.categorySnapshot)
                put("departmentSnapshot", t.departmentSnapshot.name)
                put("levelSnapshot", t.levelSnapshot.name)
                put("catalogPricePaise", t.catalogPricePaise)
                put("entryPricePaise", t.entryPricePaise)
                put("listPricePaise", t.listPricePaise)
            })
        }
        root.put("tests", testsArr)
        val commArr = JSONArray()
        details.commissions.forEach { c ->
            commArr.put(JSONObject().apply {
                put("id", c.id)
                put("entryTestId", c.entryTestId)
                put("doctorId", c.doctorId ?: JSONObject.NULL)
                put("sourceRule", c.sourceRule.name)
                put("rateType", c.rateType.name)
                put("rateValue", c.rateValue)
                put("basePricePaise", c.basePricePaise)
                put("commissionPaise", c.commissionPaise)
                put("commissionSource", c.commissionSource.name)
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
        if (deletedAutoPayments.isNotEmpty()) {
            val delArr = JSONArray()
            deletedAutoPayments.forEach { p ->
                delArr.put(JSONObject().apply {
                    put("paymentId", p.id)
                    put("entryId", p.entryId ?: JSONObject.NULL)
                    put("doctorId", p.doctorId)
                    put("paymentDate", p.paymentDate)
                    put("amountPaise", p.amountPaise)
                    put("method", p.method.name)
                    put("reference", p.reference)
                    put("notes", p.notes)
                    put("source", p.source.name)
                    put("isReversal", p.isReversal)
                    put("reversedPaymentId", p.reversedPaymentId ?: JSONObject.NULL)
                    put("linkedPaymentId", p.linkedPaymentId ?: JSONObject.NULL)
                    put("createdAt", p.createdAt)
                })
            }
            root.put("deletedAutoPayments", delArr)
            root.put("deletedAutoAmountPaise", deletedAutoPayments.sumOf { it.amountPaise })
        }
        return root.toString()
    }

    private fun buildPriceAdjustSnapshotJson(
        entryId: String,
        serialNo: Int,
        info: PriceAdjustmentAuditInfo,
        drafts: List<EntryTestDraft>,
        commByDraftId: Map<String, CommissionEngine.TestLineCommissionResult>
    ): String {
        val root = JSONObject()
        root.put("entryId", entryId)
        root.put("serialNo", serialNo)
        root.put("listTotalPaise", info.listTotalPaise)
        root.put("receivedTotalPaise", info.receivedTotalPaise)
        root.put("allocationMode", info.allocationMode.name)
        val linesArr = JSONArray()
        if (info.lines.isNotEmpty()) {
            info.lines.forEach { line ->
                linesArr.put(JSONObject().apply {
                    put("testName", line.testName)
                    put("oldPricePaise", line.oldPricePaise)
                    put("newPricePaise", line.newPricePaise)
                    put("commissionPaise", line.commissionPaise)
                })
            }
        } else {
            drafts.forEach { d ->
                val comm = commByDraftId[d.draftId]?.commissionPaise ?: 0L
                linesArr.put(JSONObject().apply {
                    put("testName", d.testName)
                    put("oldPricePaise", d.listPricePaise)
                    put("newPricePaise", d.entryPricePaise)
                    put("commissionPaise", comm)
                })
            }
        }
        root.put("tests", linesArr)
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
