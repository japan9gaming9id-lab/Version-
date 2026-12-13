package com.example.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.data.model.AuditAction
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import java.util.UUID

@Entity(tableName = "doctors")
data class DoctorEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phone: String = "",
    val clinic: String = "",
    val defaultCommissionType: CommissionRateType = CommissionRateType.NONE,
    val defaultCommissionValue: Long = 0L, // bps if PERCENT, paise if FIXED
    val openingBalancePaise: Long = 0L,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "tests_catalog")
data class TestCatalogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val category: String = "Ultrasound",
    val defaultPricePaise: Long,
    val level: TestLevel = TestLevel.NORMAL,
    val department: TestDepartment = TestDepartment.USG,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "doctor_test_rates",
    foreignKeys = [
        ForeignKey(
            entity = DoctorEntity::class,
            parentColumns = ["id"],
            childColumns = ["doctorId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TestCatalogEntity::class,
            parentColumns = ["id"],
            childColumns = ["testId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["doctorId", "testId"], unique = true),
        Index(value = ["testId"])
    ]
)
data class DoctorTestRateEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val doctorId: String,
    val testId: String,
    val commissionType: CommissionRateType,
    val commissionValue: Long, // bps if PERCENT, paise if FIXED
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "patient_entries",
    indices = [
        Index(value = ["entryDate", "serialNo"], unique = true),
        Index(value = ["doctorId"]),
        Index(value = ["entryDate"])
    ]
)
data class PatientEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val entryDate: String, // yyyy-MM-dd
    val serialNo: Int,
    val patientName: String,
    val patientAge: Int? = null,
    val patientGender: Gender = Gender.OTHER,
    val patientMobile: String = "",
    val doctorId: String? = null, // null = Self / No Doctor
    val doctorNameSnapshot: String = "Self / No Doctor",
    val totalOriginalPricePaise: Long,
    val discountPaise: Long = 0L,
    val finalCollectedPaise: Long,
    val totalCommissionPaise: Long,
    val manualOverrideType: CommissionRateType = CommissionRateType.NONE,
    val manualOverrideValue: Long = 0L,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "entry_tests",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["entryId"]), Index(value = ["testId"])]
)
data class EntryTestEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val entryId: String,
    val testId: String? = null,
    val testNameSnapshot: String,
    val categorySnapshot: String,
    val levelSnapshot: TestLevel,
    val departmentSnapshot: TestDepartment = TestDepartment.USG,
    val catalogPricePaise: Long,
    val entryPricePaise: Long,
    val listPricePaise: Long = entryPricePaise,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "entry_commissions",
    foreignKeys = [
        ForeignKey(
            entity = PatientEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = EntryTestEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryTestId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["entryId"]),
        Index(value = ["entryTestId"]),
        Index(value = ["doctorId"])
    ]
)
data class EntryCommissionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val entryId: String,
    val entryTestId: String,
    val doctorId: String? = null,
    val sourceRule: CommissionRuleSource,
    val rateType: CommissionRateType,
    val rateValue: Long, // bps or paise
    val basePricePaise: Long,
    val commissionPaise: Long,
    val updatedAt: Long = System.currentTimeMillis(),
    val commissionSource: CommissionSource = CommissionSource.AUTO
)

@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(
            entity = DoctorEntity::class,
            parentColumns = ["id"],
            childColumns = ["doctorId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["doctorId"]),
        Index(value = ["paymentDate"]),
        Index(value = ["entryId"]),
        Index(value = ["linkedPaymentId"])
    ]
)
data class PaymentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val doctorId: String,
    val paymentDate: String, // yyyy-MM-dd
    val amountPaise: Long, // positive for payment, negative for reversal
    val method: PaymentMethod,
    val reference: String = "",
    val notes: String = "",
    val isReversal: Boolean = false,
    val reversedPaymentId: String? = null,
    val linkedPaymentId: String? = null,
    val entryId: String? = null,
    val source: PaymentSource = PaymentSource.MANUAL,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "locked_months",
    indices = [Index(value = ["monthKey"], unique = true)]
)
data class LockedMonthEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val monthKey: String, // yyyy-MM
    val lockedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "serial_counters",
    indices = [Index(value = ["entryDate"], unique = true)]
)
data class SerialCounterEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val entryDate: String, // yyyy-MM-dd
    val highestSerial: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val action: AuditAction,
    val entityType: String,
    val entityId: String,
    val summary: String,
    val snapshotJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "commission_settings")
data class CommissionSettingsEntity(
    @PrimaryKey val id: String = "default",
    val normalPercentBps: Int = 5000, // 50.00%
    val level2PercentBps: Int = 3000, // 30.00%
    val globalPercentBps: Int = 4000, // 40.00%
    val pathologyPercentBps: Int = 3000, // 30.00%
    val xrayPercentBps: Int = 3000, // 30.00%
    val autoPayOnEntrySave: Boolean = true,
    val autoPayMethod: PaymentMethod = PaymentMethod.CASH,
    val updatedAt: Long = System.currentTimeMillis(),
    val normalCommissionType: CommissionRateType = CommissionRateType.PERCENT,
    val normalFixedPaise: Long = 0L,
    val level2CommissionType: CommissionRateType = CommissionRateType.PERCENT,
    val level2FixedPaise: Long = 0L,
    val globalCommissionType: CommissionRateType = CommissionRateType.PERCENT,
    val globalFixedPaise: Long = 0L,
    val pathologyCommissionType: CommissionRateType = CommissionRateType.PERCENT,
    val pathologyFixedPaise: Long = 0L,
    val xrayCommissionType: CommissionRateType = CommissionRateType.PERCENT,
    val xrayFixedPaise: Long = 0L,
    val renumberSerialsAfterDelete: Boolean = true
)

data class PatientEntryWithDetails(
    @Embedded val entry: PatientEntryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "entryId"
    )
    val tests: List<EntryTestEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "entryId"
    )
    val commissions: List<EntryCommissionEntity>
)
