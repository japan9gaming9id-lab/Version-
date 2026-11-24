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
import com.example.data.model.Gender
import com.example.data.model.PaymentMethod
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

    @TypeConverter fun fromRuleSource(value: CommissionRuleSource): String = value.name
    @TypeConverter fun toRuleSource(value: String): CommissionRuleSource = CommissionRuleSource.valueOf(value)

    @TypeConverter fun fromAuditAction(value: AuditAction): String = value.name
    @TypeConverter fun toAuditAction(value: String): AuditAction = AuditAction.valueOf(value)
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
    version = 3,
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

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "medico_lab_commission.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigration(false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
