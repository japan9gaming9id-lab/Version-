package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.AuditLogDao
import com.example.data.local.dao.CommissionSettingsDao
import com.example.data.local.dao.DoctorDao
import com.example.data.local.dao.DoctorTestRateDao
import com.example.data.local.dao.LockedMonthDao
import com.example.data.local.dao.PatientEntryDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.dao.SerialCounterDao
import com.example.data.local.dao.TestCatalogDao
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
import com.example.data.model.CommissionSource
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
import com.example.data.model.PaymentSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel

class RoomEnumConverters {
    @TypeConverter fun fromRateType(value: CommissionRateType): String = value.name
    @TypeConverter fun toRateType(value: String): CommissionRateType = CommissionRateType.valueOf(value)

    @TypeConverter fun fromTestLevel(value: TestLevel): String = value.name
    @TypeConverter fun toTestLevel(value: String): TestLevel = TestLevel.valueOf(value)

    @TypeConverter fun fromDepartment(value: TestDepartment): String = value.name
    @TypeConverter fun toDepartment(value: String): TestDepartment =
        runCatching { TestDepartment.valueOf(value) }.getOrDefault(TestDepartment.USG)

    @TypeConverter fun fromGender(value: Gender): String = value.name
    @TypeConverter fun toGender(value: String): Gender = Gender.valueOf(value)

    @TypeConverter fun fromPaymentMethod(value: PaymentMethod): String = value.name
    @TypeConverter fun toPaymentMethod(value: String): PaymentMethod = PaymentMethod.valueOf(value)

    @TypeConverter fun fromPaymentSource(value: PaymentSource): String = value.name
    @TypeConverter fun toPaymentSource(value: String): PaymentSource =
        runCatching { PaymentSource.valueOf(value) }.getOrDefault(PaymentSource.MANUAL)

    @TypeConverter fun fromRuleSource(value: CommissionRuleSource): String = value.name
    @TypeConverter fun toRuleSource(value: String): CommissionRuleSource =
        runCatching { CommissionRuleSource.valueOf(value) }.getOrDefault(CommissionRuleSource.GLOBAL_DEFAULT)

    @TypeConverter fun fromCommissionSource(value: CommissionSource): String = value.name
    @TypeConverter fun toCommissionSource(value: String): CommissionSource =
        runCatching { CommissionSource.valueOf(value) }.getOrDefault(CommissionSource.AUTO)

    @TypeConverter fun fromAuditAction(value: AuditAction): String = value.name
    @TypeConverter fun toAuditAction(value: String): AuditAction =
        runCatching { AuditAction.valueOf(value) }.getOrDefault(AuditAction.ENTRY_EDIT)
}

@Database(
    entities = [
        DoctorEntity::class,
        TestCatalogEntity::class,
        DoctorTestRateEntity::class,
        PatientEntryEntity::class,
        EntryTestEntity::class,
        EntryCommissionEntity::class,
        PaymentEntity::class,
        LockedMonthEntity::class,
        SerialCounterEntity::class,
        AuditLogEntity::class,
        CommissionSettingsEntity::class
    ],
    version = 7,
    exportSchema = false
)
@TypeConverters(RoomEnumConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun doctorDao(): DoctorDao
    abstract fun testCatalogDao(): TestCatalogDao
    abstract fun doctorTestRateDao(): DoctorTestRateDao
    abstract fun patientEntryDao(): PatientEntryDao
    abstract fun paymentDao(): PaymentDao
    abstract fun lockedMonthDao(): LockedMonthDao
    abstract fun serialCounterDao(): SerialCounterDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun commissionSettingsDao(): CommissionSettingsDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tests_catalog ADD COLUMN department TEXT NOT NULL DEFAULT 'USG'")
                db.execSQL("ALTER TABLE entry_tests ADD COLUMN departmentSnapshot TEXT NOT NULL DEFAULT 'USG'")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN pathologyPercentBps INTEGER NOT NULL DEFAULT 5000")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN xrayPercentBps INTEGER NOT NULL DEFAULT 3000")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                db.execSQL("ALTER TABLE payments ADD COLUMN entryId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE payments ADD COLUMN source TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_payments_entryId ON payments(entryId)")
                db.execSQL("UPDATE payments SET source = 'MANUAL', updatedAt = $now")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN autoPayOnEntrySave INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN autoPayMethod TEXT NOT NULL DEFAULT 'CASH'")
                db.execSQL("UPDATE commission_settings SET updatedAt = $now")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry_commissions ADD COLUMN commissionSource TEXT NOT NULL DEFAULT 'AUTO'")
                db.execSQL("UPDATE entry_commissions SET commissionSource = 'MANUAL' WHERE sourceRule IN ('MANUAL_LINE', 'MANUAL_OVERRIDE')")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN normalCommissionType TEXT NOT NULL DEFAULT 'PERCENT'")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN normalFixedPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN level2CommissionType TEXT NOT NULL DEFAULT 'PERCENT'")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN level2FixedPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN globalCommissionType TEXT NOT NULL DEFAULT 'PERCENT'")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN globalFixedPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN pathologyCommissionType TEXT NOT NULL DEFAULT 'PERCENT'")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN pathologyFixedPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN xrayCommissionType TEXT NOT NULL DEFAULT 'PERCENT'")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN xrayFixedPaise INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE payments ADD COLUMN linkedPaymentId TEXT DEFAULT NULL")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_payments_linkedPaymentId ON payments(linkedPaymentId)")
                db.execSQL("ALTER TABLE commission_settings ADD COLUMN renumberSerialsAfterDelete INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entry_tests ADD COLUMN listPricePaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE entry_tests SET listPricePaise = entryPricePaise")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "medico_lab_commission.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
