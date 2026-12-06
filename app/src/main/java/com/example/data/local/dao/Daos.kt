package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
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
import kotlinx.coroutines.flow.Flow

@Dao
interface DoctorDao {
    @Query("SELECT * FROM doctors ORDER BY name COLLATE NOCASE ASC, clinic COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<DoctorEntity>>

    @Query("SELECT * FROM doctors WHERE isActive = 1 ORDER BY name COLLATE NOCASE ASC, clinic COLLATE NOCASE ASC")
    fun observeActive(): Flow<List<DoctorEntity>>

    @Query("SELECT * FROM doctors")
    suspend fun getAll(): List<DoctorEntity>

    @Query("SELECT COUNT(*) FROM doctors")
    suspend fun getRawCount(): Int

    @Query("SELECT COUNT(*) FROM doctors WHERE isActive = 1")
    suspend fun getActiveCount(): Int

    @Query("SELECT * FROM doctors ORDER BY name COLLATE NOCASE ASC, clinic COLLATE NOCASE ASC LIMIT 15")
    suspend fun getFirst15(): List<DoctorEntity>

    @Query("SELECT * FROM doctors WHERE id = :id")
    suspend fun getById(id: String): DoctorEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(doctors: List<DoctorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(doctor: DoctorEntity)

    @Update
    suspend fun update(doctor: DoctorEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(doctors: List<DoctorEntity>)

    @Query(
        "DELETE FROM doctors WHERE id NOT IN (SELECT DISTINCT doctorId FROM patient_entries WHERE doctorId IS NOT NULL) " +
            "AND id NOT IN (SELECT DISTINCT doctorId FROM payments)"
    )
    suspend fun deleteUnusedDoctors(): Int

    @Query("DELETE FROM doctors WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM doctors")
    suspend fun deleteAll()
}

@Dao
interface TestCatalogDao {
    @Query("SELECT * FROM tests_catalog ORDER BY isActive DESC, category ASC, name ASC")
    fun observeAll(): Flow<List<TestCatalogEntity>>

    @Query("SELECT * FROM tests_catalog WHERE isActive = 1 ORDER BY category ASC, name ASC")
    fun observeActive(): Flow<List<TestCatalogEntity>>

    @Query("SELECT * FROM tests_catalog")
    suspend fun getAll(): List<TestCatalogEntity>

    @Query("SELECT * FROM tests_catalog WHERE id = :id")
    suspend fun getById(id: String): TestCatalogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(test: TestCatalogEntity)

    @Update
    suspend fun update(test: TestCatalogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tests: List<TestCatalogEntity>)

    @Query("DELETE FROM tests_catalog WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM tests_catalog")
    suspend fun deleteAll()
}

@Dao
interface DoctorTestRateDao {
    @Query("SELECT * FROM doctor_test_rates ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<DoctorTestRateEntity>>

    @Query("SELECT * FROM doctor_test_rates WHERE doctorId = :doctorId")
    fun observeForDoctor(doctorId: String): Flow<List<DoctorTestRateEntity>>

    @Query("SELECT * FROM doctor_test_rates WHERE doctorId = :doctorId AND testId = :testId LIMIT 1")
    suspend fun getRate(doctorId: String, testId: String): DoctorTestRateEntity?

    @Query("SELECT * FROM doctor_test_rates WHERE doctorId = :doctorId")
    suspend fun getRatesForDoctor(doctorId: String): List<DoctorTestRateEntity>

    @Query("SELECT * FROM doctor_test_rates")
    suspend fun getAll(): List<DoctorTestRateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rate: DoctorTestRateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rates: List<DoctorTestRateEntity>)

    @Query("DELETE FROM doctor_test_rates WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM doctor_test_rates")
    suspend fun deleteAll()
}

@Dao
interface PatientEntryDao {
    @Transaction
    @Query("SELECT * FROM patient_entries ORDER BY entryDate DESC, serialNo DESC")
    fun observeAllWithDetails(): Flow<List<PatientEntryWithDetails>>

    @Transaction
    @Query("SELECT * FROM patient_entries WHERE id = :id")
    suspend fun getWithDetailsById(id: String): PatientEntryWithDetails?

    @Transaction
    @Query("SELECT * FROM patient_entries WHERE entryDate = :entryDate ORDER BY serialNo ASC")
    suspend fun getWithDetailsByDate(entryDate: String): List<PatientEntryWithDetails>

    @Transaction
    @Query("SELECT * FROM patient_entries WHERE doctorId = :doctorId ORDER BY entryDate DESC, serialNo DESC")
    fun observeByDoctor(doctorId: String): Flow<List<PatientEntryWithDetails>>

    @Transaction
    @Query(
        "SELECT pe.* FROM patient_entries pe " +
            "INNER JOIN doctors d ON pe.doctorId = d.id " +
            "WHERE pe.entryDate >= :fromDate AND pe.entryDate <= :toDate " +
            "ORDER BY pe.entryDate ASC, d.name COLLATE NOCASE ASC, d.clinic COLLATE NOCASE ASC, pe.serialNo ASC"
    )
    suspend fun getEntriesWithDetailsJoinedDoctors(
        fromDate: String,
        toDate: String
    ): List<PatientEntryWithDetails>

    @Query("SELECT * FROM patient_entries ORDER BY entryDate DESC, serialNo DESC")
    suspend fun getAllEntries(): List<PatientEntryEntity>

    @Query("SELECT * FROM entry_tests")
    suspend fun getAllEntryTests(): List<EntryTestEntity>

    @Query("SELECT * FROM entry_commissions")
    suspend fun getAllEntryCommissions(): List<EntryCommissionEntity>

    @Query("SELECT serialNo FROM patient_entries WHERE entryDate = :entryDate ORDER BY serialNo ASC")
    suspend fun getSerialsForDate(entryDate: String): List<Int>

    @Query("SELECT * FROM patient_entries WHERE entryDate = :entryDate ORDER BY serialNo ASC")
    suspend fun getEntriesByDateAscending(entryDate: String): List<PatientEntryEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntry(entry: PatientEntryEntity)

    @Update
    suspend fun updateEntry(entry: PatientEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<PatientEntryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntryTests(tests: List<EntryTestEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntryCommissions(commissions: List<EntryCommissionEntity>)

    @Query("DELETE FROM entry_tests WHERE entryId = :entryId")
    suspend fun deleteEntryTestsForEntry(entryId: String)

    @Query("DELETE FROM entry_commissions WHERE entryId = :entryId")
    suspend fun deleteEntryCommissionsForEntry(entryId: String)

    @Query("UPDATE patient_entries SET doctorId = :newDoctorId WHERE doctorId = :oldDoctorId")
    suspend fun repointDoctorId(oldDoctorId: String, newDoctorId: String)

    @Query("UPDATE entry_commissions SET doctorId = :newDoctorId WHERE doctorId = :oldDoctorId")
    suspend fun repointCommissionDoctorId(oldDoctorId: String, newDoctorId: String)

    @Query("UPDATE entry_tests SET testId = :newTestId WHERE testId = :oldTestId")
    suspend fun repointTestId(oldTestId: String, newTestId: String)

    @Query("DELETE FROM patient_entries WHERE id = :entryId")
    suspend fun deleteEntryById(entryId: String)

    @Query("DELETE FROM entry_commissions")
    suspend fun deleteAllEntryCommissions()

    @Query("DELETE FROM entry_tests")
    suspend fun deleteAllEntryTests()

    @Query("DELETE FROM patient_entries")
    suspend fun deleteAllEntries()
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payments ORDER BY paymentDate DESC, createdAt DESC")
    fun observeAll(): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE doctorId = :doctorId ORDER BY paymentDate DESC, createdAt DESC")
    fun observeForDoctor(doctorId: String): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments")
    suspend fun getAll(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE id = :id")
    suspend fun getById(id: String): PaymentEntity?

    @Query("SELECT * FROM payments WHERE entryId = :entryId ORDER BY createdAt ASC")
    suspend fun getByEntryId(entryId: String): List<PaymentEntity>

    @Query("SELECT reversedPaymentId FROM payments WHERE reversedPaymentId IS NOT NULL")
    suspend fun getAllReversedPaymentIds(): List<String>

    @Query("SELECT COUNT(*) FROM payments WHERE linkedPaymentId = :reversalId")
    suspend fun getUndosForReversalCount(reversalId: String): Int

    @Query("SELECT linkedPaymentId FROM payments WHERE linkedPaymentId IS NOT NULL")
    suspend fun getAllUndoneReversalIds(): List<String>

    @Query("SELECT COALESCE(SUM(amountPaise), 0) FROM payments WHERE doctorId = :doctorId")
    suspend fun getNetPaidForDoctor(doctorId: String): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(payment: PaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(payments: List<PaymentEntity>)

    @Update
    suspend fun update(payment: PaymentEntity)

    @Query("UPDATE payments SET reference = :reference, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updatePaymentReference(id: String, reference: String, updatedAt: Long)

    @Query("UPDATE payments SET doctorId = :newDoctorId WHERE doctorId = :oldDoctorId")
    suspend fun repointDoctorId(oldDoctorId: String, newDoctorId: String)

    @Query("DELETE FROM payments WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM payments WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM payments")
    suspend fun deleteAll()
}

@Dao
interface LockedMonthDao {
    @Query("SELECT * FROM locked_months ORDER BY monthKey DESC")
    fun observeAll(): Flow<List<LockedMonthEntity>>

    @Query("SELECT * FROM locked_months WHERE monthKey = :monthKey LIMIT 1")
    suspend fun getByMonthKey(monthKey: String): LockedMonthEntity?

    @Query("SELECT * FROM locked_months")
    suspend fun getAll(): List<LockedMonthEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lockedMonth: LockedMonthEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(months: List<LockedMonthEntity>)

    @Query("DELETE FROM locked_months WHERE monthKey = :monthKey")
    suspend fun deleteByMonthKey(monthKey: String)

    @Query("DELETE FROM locked_months")
    suspend fun deleteAll()
}

@Dao
interface SerialCounterDao {
    @Query("SELECT * FROM serial_counters")
    suspend fun getAll(): List<SerialCounterEntity>

    @Query("SELECT * FROM serial_counters WHERE entryDate = :entryDate LIMIT 1")
    suspend fun getForDate(entryDate: String): SerialCounterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(counter: SerialCounterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(counters: List<SerialCounterEntity>)

    @Query("DELETE FROM serial_counters")
    suspend fun deleteAll()
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC")
    suspend fun getAll(): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<AuditLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<AuditLogEntity>)

    @Query("DELETE FROM audit_logs")
    suspend fun deleteAll()
}

@Dao
interface CommissionSettingsDao {
    @Query("SELECT * FROM commission_settings WHERE id = 'default' LIMIT 1")
    fun observeDefault(): Flow<CommissionSettingsEntity?>

    @Query("SELECT * FROM commission_settings WHERE id = 'default' LIMIT 1")
    suspend fun getDefault(): CommissionSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: CommissionSettingsEntity)

    @Query("DELETE FROM commission_settings")
    suspend fun deleteAll()
}
