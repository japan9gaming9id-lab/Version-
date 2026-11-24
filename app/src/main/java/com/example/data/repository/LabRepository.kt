package com.example.data.repository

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
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.SerialCounterEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.CommissionEngine
import com.example.domain.DateUtils
import com.example.domain.MoneyUtils
import com.example.domain.SerialManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
    val notes: String = ""
)

data class EntryTestDraft(
    val draftId: String = UUID.randomUUID().toString(),
    val testId: String?,
    val testName: String,
    val category: String,
    val level: TestLevel,
    val department: TestDepartment = TestDepartment.USG,
    val catalogPricePaise: Long,
    val entryPricePaise: Long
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
        pathologyPercentBps: Int = 5000
    ) {
        val current = getSettings()
        val updated = CommissionSettingsEntity(
            id = "default",
            normalPercentBps = normalPercentBps.coerceIn(0, 10000),
            level2PercentBps = level2PercentBps.coerceIn(0, 10000),
            globalPercentBps = globalPercentBps.coerceIn(0, 10000),
            pathologyPercentBps = pathologyPercentBps.coerceIn(0, 10000),
            updatedAt = System.currentTimeMillis()
        )
        db.withTransaction {
            settingsDao.upsert(updated)
            if (current.normalPercentBps != updated.normalPercentBps ||
                current.level2PercentBps != updated.level2PercentBps ||
                current.globalPercentBps != updated.globalPercentBps ||
                current.pathologyPercentBps != updated.pathologyPercentBps
            ) {
                auditDao.insert(
                    AuditLogEntity(
                        action = AuditAction.RATE_CHANGE,
                        entityType = "SETTINGS",
                        entityId = "default",
                        summary = "Updated commission rates: USG Normal ${MoneyUtils.bpsToPercentString(updated.normalPercentBps)}, USG L2 ${MoneyUtils.bpsToPercentString(updated.level2PercentBps)}, Pathology ${MoneyUtils.bpsToPercentString(updated.pathologyPercentBps)}, Global ${MoneyUtils.bpsToPercentString(updated.globalPercentBps)}",
                        snapshotJson = JSONObject().apply {
                            put("normalPercentBps", updated.normalPercentBps)
                            put("level2PercentBps", updated.level2PercentBps)
                            put("pathologyPercentBps", updated.pathologyPercentBps)
                            put("globalPercentBps", updated.globalPercentBps)
                        }.toString()
                    )
                )
            }
        }
    }

    suspend fun previewNextSerial(entryDate: String): Int {
        val used = entryDao.getSerialsForDate(entryDate)
        return SerialManager.nextAvailableSerial(used)
    }

    suspend fun isMonthLocked(monthKey: String): Boolean {
        return lockedMonthDao.getByMonthKey(monthKey) != null
    }

    suspend fun savePatientEntry(request: EntrySaveRequest): PatientEntryWithDetails {
        require(request.patientName.isNotBlank()) { "Patient name is required" }
        require(request.tests.isNotEmpty()) { "At least one test is required" }

        val targetMonth = DateUtils.monthKeyOf(request.entryDate)
        return db.withTransaction {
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
                        department = it.department
                    )
                },
                discountPaise = request.discountPaise,
                manualOverrideType = request.manualOverrideType,
                manualOverrideValue = request.manualOverrideValue,
                doctorTestRates = ratesMap,
                settings = settings
            )

            val now = System.currentTimeMillis()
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
                    updatedAt = now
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

            PatientEntryWithDetails(
                entry = entryEntity,
                tests = entryTestEntities,
                commissions = commissionEntities
            )
        }
    }

    suspend fun deletePatientEntry(entryId: String) {
        db.withTransaction {
            val existing = entryDao.getWithDetailsById(entryId) ?: return@withTransaction
            val monthKey = DateUtils.monthKeyOf(existing.entry.entryDate)
            if (lockedMonthDao.getByMonthKey(monthKey) != null) {
                throw MonthLockedException(monthKey)
            }
            val snapshotJson = buildEntrySnapshotJson(existing)
            auditDao.insert(
                AuditLogEntity(
                    action = AuditAction.ENTRY_DELETE,
                    entityType = "PATIENT_ENTRY",
                    entityId = existing.entry.id,
                    summary = "Deleted Serial #${existing.entry.serialNo} (${existing.entry.entryDate}) - ${existing.entry.patientName} (${MoneyUtils.formatPaise(existing.entry.finalCollectedPaise)})",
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
        val defaultCategory = if (test.department == TestDepartment.PATHOLOGY) "Pathology" else "Ultrasound"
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

    suspend fun loadStandardUsgTests(): Int {
        val existingNames = testDao.getAll().map { it.name.trim().lowercase() }.toHashSet()
        val now = System.currentTimeMillis()
        val standardTests = listOf(
            Triple("USG Whole Abdomen", "Abdomen", 900_00L to TestLevel.NORMAL),
            Triple("USG Upper Abdomen", "Abdomen", 700_00L to TestLevel.NORMAL),
            Triple("USG Lower Abdomen / Pelvis", "Pelvis", 700_00L to TestLevel.NORMAL),
            Triple("USG KUB (Kidney, Ureter, Bladder)", "Urology", 800_00L to TestLevel.NORMAL),
            Triple("USG KUB + PVR", "Urology", 900_00L to TestLevel.NORMAL),
            Triple("USG Early Pregnancy (TVS/TAS)", "Obstetrics", 800_00L to TestLevel.NORMAL),
            Triple("USG Obstetric / Growth Scan", "Obstetrics", 900_00L to TestLevel.NORMAL),
            Triple("USG NT / NB Scan (11-14 Weeks)", "Obstetrics", 1400_00L to TestLevel.LEVEL_2),
            Triple("USG Level 2 / Anomaly Scan (TIFFA)", "Obstetrics", 2200_00L to TestLevel.LEVEL_2),
            Triple("USG Obstetric Colour Doppler", "Doppler", 1800_00L to TestLevel.LEVEL_2),
            Triple("USG Follicular Study (Per Sitting)", "Gynaecology", 500_00L to TestLevel.NORMAL),
            Triple("USG TVS Pelvis", "Gynaecology", 1000_00L to TestLevel.NORMAL),
            Triple("USG Thyroid / Neck", "Small Parts", 900_00L to TestLevel.NORMAL),
            Triple("USG Bilateral Breast (Sonomammography)", "Small Parts", 1400_00L to TestLevel.LEVEL_2),
            Triple("USG Scrotum & Testes", "Small Parts", 900_00L to TestLevel.NORMAL),
            Triple("USG Cranial / Neonatal Brain", "Paediatric", 1000_00L to TestLevel.NORMAL),
            Triple("USG Carotid Colour Doppler", "Doppler", 2000_00L to TestLevel.LEVEL_2),
            Triple("USG Lower Limb Venous / Arterial Doppler", "Doppler", 2200_00L to TestLevel.LEVEL_2)
        )
        val toInsert = standardTests.mapNotNull { (name, category, priceAndLevel) ->
            if (existingNames.contains(name.lowercase())) {
                null
            } else {
                TestCatalogEntity(
                    name = name,
                    category = category,
                    defaultPricePaise = priceAndLevel.first,
                    level = priceAndLevel.second,
                    department = TestDepartment.USG,
                    isActive = true,
                    createdAt = now,
                    updatedAt = now
                )
            }
        }
        if (toInsert.isNotEmpty()) {
            testDao.upsertAll(toInsert)
        }
        return toInsert.size
    }

    suspend fun loadStandardPathologyTests(): Int {
        val existingNames = testDao.getAll().map { it.name.trim().lowercase() }.toHashSet()
        val now = System.currentTimeMillis()
        val standardPathology = listOf(
            Triple("CBC", "Hematology", 300_00L),
            Triple("Hemoglobin", "Hematology", 150_00L),
            Triple("ESR", "Hematology", 150_00L),
            Triple("Blood Group", "Hematology", 150_00L),
            Triple("Bleeding Time/Clotting Time", "Hematology", 150_00L),
            Triple("Platelet Count", "Hematology", 200_00L),
            Triple("Blood Sugar Fasting", "Biochemistry", 100_00L),
            Triple("Blood Sugar PP", "Biochemistry", 100_00L),
            Triple("Blood Sugar Random", "Biochemistry", 100_00L),
            Triple("HbA1c", "Biochemistry", 500_00L),
            Triple("Urine Routine", "Clinical Pathology", 150_00L),
            Triple("Urine Culture", "Microbiology", 500_00L),
            Triple("Lipid Profile", "Biochemistry", 600_00L),
            Triple("Liver Function Test (LFT)", "Biochemistry", 600_00L),
            Triple("Kidney Function Test (KFT)", "Biochemistry", 600_00L),
            Triple("Serum Creatinine", "Biochemistry", 200_00L),
            Triple("Blood Urea", "Biochemistry", 200_00L),
            Triple("Uric Acid", "Biochemistry", 250_00L),
            Triple("Serum Bilirubin", "Biochemistry", 250_00L),
            Triple("SGOT", "Biochemistry", 200_00L),
            Triple("SGPT", "Biochemistry", 200_00L),
            Triple("Alkaline Phosphatase", "Biochemistry", 250_00L),
            Triple("Serum Calcium", "Biochemistry", 250_00L),
            Triple("Thyroid Profile (T3 T4 TSH)", "Hormones", 600_00L),
            Triple("TSH", "Hormones", 300_00L),
            Triple("Vitamin D", "Vitamins", 1200_00L),
            Triple("Vitamin B12", "Vitamins", 1000_00L),
            Triple("Widal", "Serology", 250_00L),
            Triple("Malaria Antigen", "Serology", 350_00L),
            Triple("Dengue NS1", "Serology", 800_00L),
            Triple("Dengue IgG/IgM", "Serology", 800_00L),
            Triple("Typhoid IgM", "Serology", 500_00L),
            Triple("HIV", "Serology", 400_00L),
            Triple("HBsAg", "Serology", 350_00L),
            Triple("HCV", "Serology", 500_00L),
            Triple("VDRL", "Serology", 250_00L),
            Triple("CRP", "Immunology", 450_00L),
            Triple("RA Factor", "Immunology", 450_00L),
            Triple("ASO Titre", "Immunology", 450_00L),
            Triple("Pregnancy Test (UPT)", "Clinical Pathology", 150_00L),
            Triple("Stool Routine", "Clinical Pathology", 150_00L),
            Triple("Sputum AFB", "Microbiology", 250_00L),
            Triple("PSA", "Hormones", 700_00L),
            Triple("Semen Analysis", "Clinical Pathology", 400_00L)
        )
        val toInsert = standardPathology.mapNotNull { (name, category, pricePaise) ->
            if (existingNames.contains(name.lowercase())) {
                null
            } else {
                TestCatalogEntity(
                    name = name,
                    category = category,
                    defaultPricePaise = pricePaise,
                    level = TestLevel.NORMAL,
                    department = TestDepartment.PATHOLOGY,
                    isActive = true,
                    createdAt = now,
                    updatedAt = now
                )
            }
        }
        if (toInsert.isNotEmpty()) {
            testDao.upsertAll(toInsert)
        }
        return toInsert.size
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

    private fun buildEntrySnapshotJson(details: PatientEntryWithDetails): String {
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
        return root.toString()
    }
}
