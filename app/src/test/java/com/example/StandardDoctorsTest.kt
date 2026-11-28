package com.example

import com.example.backup.CsvBackupManager
import com.example.data.catalog.StandardDoctors
import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.CommissionEngine
import com.example.domain.DoctorCommissionCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandardDoctorsTest {

    @Test
    fun `catalog contains exact 128 distinct name-address doctors including empty addresses`() {
        assertEquals(128, StandardDoctors.doctors.size)

        val distinctPairs = StandardDoctors.doctors
            .map { (name, address) -> StandardDoctors.doctorKey(name, address) }
            .toSet()
        assertEquals(128, distinctPairs.size)

        // Verify entries with empty address exist as exact ""
        assertTrue(StandardDoctors.doctors.contains("Saddam Seikh" to ""))
        assertTrue(StandardDoctors.doctors.contains("Jitendra Kumar" to ""))

        // Verify duplicate-name doctors with different addresses are preserved
        val sKumarCount = StandardDoctors.doctors.count { it.first == "S. Kumar BAMS" }
        val pkSarkarCount = StandardDoctors.doctors.count { it.first == "P.K Sarkar" }
        val akMishraCount = StandardDoctors.doctors.count { it.first == "A.K Mishra" }
        val mkSinghCount = StandardDoctors.doctors.count { it.first == "M.K Singh BHMS" }
        val pnSinghCount = StandardDoctors.doctors.count { it.first == "P.N Singh" }
        assertTrue(sKumarCount >= 2)
        assertTrue(pkSarkarCount >= 2)
        assertTrue(akMishraCount >= 2)
        assertTrue(mkSinghCount >= 2)
        assertTrue(pnSinghCount >= 2)
    }

    @Test
    fun `empty db loads all 128 doctors with 50 percent default commission and second run skips all`() {
        val firstRun = StandardDoctors.prepareMergeInsert(existingDoctors = emptyList(), now = 1700000000000L)
        assertEquals(128, firstRun.addedCount)
        assertEquals(0, firstRun.skippedCount)
        assertEquals(128, firstRun.insertedDoctors.size)

        // All 128 have unique UUIDs, non-empty name, name != clinic, active=true, empty phone, opening=0, PERCENT 5000 bps (50%)
        val uniqueIds = firstRun.insertedDoctors.map { it.id }.toSet()
        assertEquals(128, uniqueIds.size)
        firstRun.insertedDoctors.forEach { doc ->
            assertTrue(doc.name.isNotBlank())
            assertTrue(doc.name != doc.clinic)
            assertTrue(doc.isActive)
            assertEquals("", doc.phone)
            assertEquals(0L, doc.openingBalancePaise)
            assertEquals(CommissionRateType.PERCENT, doc.defaultCommissionType)
            assertEquals(5000L, doc.defaultCommissionValue)
            assertEquals(1700000000000L, doc.createdAt)
            assertEquals(1700000000000L, doc.updatedAt)
        }

        // Second run skips all 128 without inserting duplicates
        val secondRun = StandardDoctors.prepareMergeInsert(existingDoctors = firstRun.insertedDoctors, now = 1700000005000L)
        assertEquals(0, secondRun.addedCount)
        assertEquals(128, secondRun.skippedCount)
        assertTrue(secondRun.insertedDoctors.isEmpty())

        // Deterministic IDs are stable across runs and whitespace/casing variations
        val freshAgain = StandardDoctors.prepareMergeInsert(existingDoctors = emptyList(), now = 1700000009000L)
        assertEquals(firstRun.insertedDoctors.map { it.id }, freshAgain.insertedDoctors.map { it.id })
        assertEquals(
            StandardDoctors.deterministicId("P.K Sarkar", "Bawna"),
            StandardDoctors.deterministicId("  p.k sarkar ", " bawna ")
        )
    }

    @Test
    fun `duplicate check uses both name and address case-insensitively and preserves existing doctor`() {
        val existing = listOf(
            DoctorEntity(
                id = "custom-existing-id",
                name = "  p.k sarkar ",
                phone = "9999999999",
                clinic = "  bawna ",
                defaultCommissionType = CommissionRateType.PERCENT,
                defaultCommissionValue = 4000L,
                openingBalancePaise = 250_00L,
                isActive = true
            )
        )

        val result = StandardDoctors.prepareMergeInsert(existingDoctors = existing, now = 1700000001000L)
        // Only ("P.K Sarkar", "Bawna") matches existing; ("P.K Sarkar", "Batrauli") must still be added
        assertEquals(127, result.addedCount)
        assertEquals(1, result.skippedCount)
        assertFalse(result.insertedDoctors.any { it.name.equals("P.K Sarkar", ignoreCase = true) && it.clinic.equals("Bawna", ignoreCase = true) })
        assertTrue(result.insertedDoctors.any { it.name == "P.K Sarkar" && it.clinic == "Batrauli" })
    }

    @Test
    fun `bulk doctor 50 percent default applies to USG Level 2 Pathology XRay while manual and special rate win`() {
        val firstRun = StandardDoctors.prepareMergeInsert(existingDoctors = emptyList(), now = 1700000000000L)
        val bulkDoc = firstRun.insertedDoctors.first { it.name == "Bihar jach Ghar" }
        val defaultSettings = CommissionSettingsEntity(
            normalPercentBps = 5000,
            level2PercentBps = 3000,
            globalPercentBps = 4000,
            pathologyPercentBps = 3000,
            xrayPercentBps = 3000
        )

        // USG Level 2 + Pathology + X-Ray: all get 50% via Priority 3 DOCTOR_DEFAULT
        val normalResult = CommissionEngine.calculateEntryCommissions(
            doctor = bulkDoc,
            lines = listOf(
                CommissionEngine.TestLineInput("l1", "t_l2", "USG - LEVEL 2", TestLevel.LEVEL_2, 2200_00L, TestDepartment.USG),
                CommissionEngine.TestLineInput("l2", "t_path", "CBC", TestLevel.NORMAL, 400_00L, TestDepartment.PATHOLOGY),
                CommissionEngine.TestLineInput("l3", "t_xray", "CHEST PA", TestLevel.NORMAL, 500_00L, TestDepartment.XRAY)
            ),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(1100_00L, normalResult.lineResults[0].commissionPaise)
        assertEquals(CommissionRuleSource.DOCTOR_DEFAULT, normalResult.lineResults[0].sourceRule)
        assertEquals(200_00L, normalResult.lineResults[1].commissionPaise)
        assertEquals(CommissionRuleSource.DOCTOR_DEFAULT, normalResult.lineResults[1].sourceRule)
        assertEquals(250_00L, normalResult.lineResults[2].commissionPaise)
        assertEquals(CommissionRuleSource.DOCTOR_DEFAULT, normalResult.lineResults[2].sourceRule)

        // Priority 2 (Doctor + Test special rate) still overrides 50% doctor default
        val specialRates = mapOf(
            "t_l2" to DoctorTestRateEntity(
                id = "r1",
                doctorId = bulkDoc.id,
                testId = "t_l2",
                commissionType = CommissionRateType.FIXED,
                commissionValue = 600_00L
            )
        )
        val specialResult = CommissionEngine.calculateEntryCommissions(
            doctor = bulkDoc,
            lines = listOf(
                CommissionEngine.TestLineInput("l1", "t_l2", "USG - LEVEL 2", TestLevel.LEVEL_2, 2200_00L, TestDepartment.USG)
            ),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = specialRates,
            settings = defaultSettings
        )
        assertEquals(600_00L, specialResult.totalCommissionPaise)
        assertEquals(CommissionRuleSource.DOCTOR_TEST_RATE, specialResult.lineResults[0].sourceRule)

        // Priority 1 (Manual override) still overrides everything
        val manualResult = CommissionEngine.calculateEntryCommissions(
            doctor = bulkDoc,
            lines = listOf(
                CommissionEngine.TestLineInput("l1", "t_l2", "USG - LEVEL 2", TestLevel.LEVEL_2, 2200_00L, TestDepartment.USG)
            ),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.PERCENT,
            manualOverrideValue = 2500L,
            doctorTestRates = specialRates,
            settings = defaultSettings
        )
        assertEquals(550_00L, manualResult.totalCommissionPaise)
        assertEquals(CommissionRuleSource.MANUAL_OVERRIDE, manualResult.lineResults[0].sourceRule)
    }

    @Test
    fun `doctor search matches both name and address case-insensitively and handles empty clinic in CSV`() {
        val docs = StandardDoctors.prepareMergeInsert(emptyList(), now = 1700000000000L).insertedDoctors
        val saddam = docs.first { it.name == "Saddam Seikh" }
        val akSinghKhushboo = docs.first { it.name == "A.K Singh" && it.clinic == "Khushboo clinic" }

        assertTrue(DoctorCommissionCalculator.matchesDoctorQuery(akSinghKhushboo, "khushboo"))
        assertTrue(DoctorCommissionCalculator.matchesDoctorQuery(akSinghKhushboo, "a.k singh"))
        assertFalse(DoctorCommissionCalculator.matchesDoctorQuery(akSinghKhushboo, "rampur"))
        assertTrue(DoctorCommissionCalculator.matchesDoctorQuery(saddam, "saddam"))

        // Verify CSV roundtrip format handles empty clinic + PERCENT 5000
        val row = CsvBackupManager.encodeRow(
            listOf(
                saddam.id,
                saddam.name,
                saddam.phone,
                saddam.clinic,
                saddam.defaultCommissionType.name,
                saddam.defaultCommissionValue.toString(),
                saddam.openingBalancePaise.toString(),
                saddam.isActive.toString(),
                saddam.createdAt.toString(),
                saddam.updatedAt.toString()
            )
        )
        val parsed = CsvBackupManager.parseCsvRecords(row)[0]
        assertEquals("Saddam Seikh", parsed[1])
        assertEquals("", parsed[3])
        assertEquals("PERCENT", parsed[4])
        assertEquals("5000", parsed[5])
    }
}
