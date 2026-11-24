package com.example

import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.TestLevel
import com.example.domain.CommissionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommissionEngineTest {

    private val defaultSettings = CommissionSettingsEntity(
        normalPercentBps = 5000, // 50%
        level2PercentBps = 3000, // 30%
        globalPercentBps = 4000  // 40%
    )

    private val testNormal = CommissionEngine.TestLineInput(
        tempLineId = "l1",
        testId = "t1",
        testName = "USG Whole Abdomen",
        level = TestLevel.NORMAL,
        originalPricePaise = 1000_00L
    )

    private val testLevel2 = CommissionEngine.TestLineInput(
        tempLineId = "l2",
        testId = "t2",
        testName = "USG Anomaly Scan",
        level = TestLevel.LEVEL_2,
        originalPricePaise = 2000_00L
    )

    private val plainDoctor = DoctorEntity(
        id = "d1",
        name = "Dr. Sharma",
        defaultCommissionType = CommissionRateType.NONE,
        defaultCommissionValue = 0L
    )

    @Test
    fun `self or no doctor always returns zero commission`() {
        val result = CommissionEngine.calculateEntryCommissions(
            doctor = null,
            lines = listOf(testNormal, testLevel2),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.PERCENT,
            manualOverrideValue = 5000L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(0L, result.totalCommissionPaise)
        assertTrue(result.lineResults.all { it.sourceRule == CommissionRuleSource.SELF_ZERO })
    }

    @Test
    fun `discount does not reduce commission calculated on original price`() {
        val result = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal), // 1000.00 -> 50% = 500.00
            discountPaise = 300_00L,    // collected = 700.00
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(1000_00L, result.totalOriginalPricePaise)
        assertEquals(700_00L, result.finalCollectedPaise)
        assertEquals(500_00L, result.totalCommissionPaise)
    }

    @Test
    fun `priority order 1 manual override beats 2 special rate beats 3 doctor default beats 4 test level`() {
        val specialRates = mapOf(
            "t1" to DoctorTestRateEntity(
                doctorId = "d1",
                testId = "t1",
                commissionType = CommissionRateType.FIXED,
                commissionValue = 250_00L
            )
        )
        val docWithDefault = plainDoctor.copy(
            defaultCommissionType = CommissionRateType.PERCENT,
            defaultCommissionValue = 3500L // 35%
        )

        // Priority 1: Manual override 60% beats everything
        val r1 = CommissionEngine.calculateEntryCommissions(
            doctor = docWithDefault,
            lines = listOf(testNormal, testLevel2),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.PERCENT,
            manualOverrideValue = 6000L,
            doctorTestRates = specialRates,
            settings = defaultSettings
        )
        assertEquals(600_00L + 1200_00L, r1.totalCommissionPaise)
        assertTrue(r1.lineResults.all { it.sourceRule == CommissionRuleSource.MANUAL_OVERRIDE })

        // Priority 2 (t1 = 250 fixed) & Priority 3 (t2 = 35% doctor default = 700)
        val r23 = CommissionEngine.calculateEntryCommissions(
            doctor = docWithDefault,
            lines = listOf(testNormal, testLevel2),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = specialRates,
            settings = defaultSettings
        )
        assertEquals(250_00L, r23.lineResults[0].commissionPaise)
        assertEquals(CommissionRuleSource.DOCTOR_TEST_RATE, r23.lineResults[0].sourceRule)
        assertEquals(700_00L, r23.lineResults[1].commissionPaise)
        assertEquals(CommissionRuleSource.DOCTOR_DEFAULT, r23.lineResults[1].sourceRule)

        // Priority 4: Normal 50% (500) + Level 2 30% (600)
        val r4 = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal, testLevel2),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(500_00L + 600_00L, r4.totalCommissionPaise)
        assertEquals(CommissionRuleSource.TEST_LEVEL, r4.lineResults[0].sourceRule)
    }

    @Test
    fun `commission never exceeds original test price`() {
        val r = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal), // 1000.00
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.FIXED,
            manualOverrideValue = 5000_00L, // > price
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(1000_00L, r.totalCommissionPaise)
    }

    @Test
    fun `global fallback used when test level rate is zero`() {
        val zeroLevelSettings = CommissionSettingsEntity(
            normalPercentBps = 0,
            level2PercentBps = 0,
            globalPercentBps = 4000,
            pathologyPercentBps = 0,
            xrayPercentBps = 0
        )
        val r = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = zeroLevelSettings
        )
        assertEquals(400_00L, r.totalCommissionPaise)
        assertEquals(CommissionRuleSource.GLOBAL_DEFAULT, r.lineResults[0].sourceRule)
    }

    @Test
    fun `pathology and xray tests default to 30 percent and respect editable rates`() {
        val defaults = CommissionSettingsEntity()
        assertEquals(3000, defaults.pathologyPercentBps)
        assertEquals(3000, defaults.xrayPercentBps)

        val pathLine = CommissionEngine.TestLineInput(
            tempLineId = "p1",
            testId = "cbc1",
            testName = "CBC",
            department = com.example.data.model.TestDepartment.PATHOLOGY,
            level = TestLevel.NORMAL,
            originalPricePaise = 400_00L
        )
        val xrayLine = CommissionEngine.TestLineInput(
            tempLineId = "x1",
            testId = "chest1",
            testName = "CHEST AP/PA",
            department = com.example.data.model.TestDepartment.XRAY,
            level = TestLevel.NORMAL,
            originalPricePaise = 400_00L
        )
        val customSettings = CommissionSettingsEntity(
            normalPercentBps = 5000,
            level2PercentBps = 3000,
            globalPercentBps = 4000,
            pathologyPercentBps = 3500, // 35%
            xrayPercentBps = 2500       // 25%
        )
        val mixed = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal, pathLine, xrayLine),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = customSettings
        )
        assertEquals(500_00L, mixed.lineResults[0].commissionPaise) // USG 50% of 1000
        assertEquals(140_00L, mixed.lineResults[1].commissionPaise) // Pathology 35% of 400
        assertEquals(100_00L, mixed.lineResults[2].commissionPaise) // X-Ray 25% of 400
        assertEquals(740_00L, mixed.totalCommissionPaise)

        val defaultMixed = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(pathLine, xrayLine),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaults
        )
        assertEquals(120_00L, defaultMixed.lineResults[0].commissionPaise) // 30% of 400
        assertEquals(120_00L, defaultMixed.lineResults[1].commissionPaise) // 30% of 400
    }
}
