package com.example

import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.CommissionSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import com.example.domain.CommissionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            department = TestDepartment.PATHOLOGY,
            level = TestLevel.NORMAL,
            originalPricePaise = 400_00L
        )
        val xrayLine = CommissionEngine.TestLineInput(
            tempLineId = "x1",
            testId = "chest1",
            testName = "CHEST AP/PA",
            department = TestDepartment.XRAY,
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

    @Test
    fun `per-test manual commission beats entry override special rate and doctor default while preserving auto amount`() {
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
            defaultCommissionValue = 4000L
        )
        val manualLine1 = CommissionEngine.TestLineInput(
            tempLineId = "m1",
            testId = "t1",
            testName = "USG Whole Abdomen",
            level = TestLevel.NORMAL,
            originalPricePaise = 500_00L,
            manualCommissionType = CommissionRateType.FIXED,
            manualCommissionValue = 100_00L
        )
        val autoLine2 = CommissionEngine.TestLineInput(
            tempLineId = "m2",
            testId = "t2",
            testName = "USG Anomaly Scan",
            level = TestLevel.LEVEL_2,
            originalPricePaise = 1000_00L
        )

        val result = CommissionEngine.calculateEntryCommissions(
            doctor = docWithDefault,
            lines = listOf(manualLine1, autoLine2),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.PERCENT,
            manualOverrideValue = 6000L, // entry override = 60% -> 300 on line1, 600 on line2
            doctorTestRates = specialRates,
            settings = defaultSettings
        )

        assertEquals(100_00L, result.lineResults[0].commissionPaise)
        assertEquals(CommissionRuleSource.MANUAL_LINE, result.lineResults[0].sourceRule)
        assertEquals(CommissionSource.MANUAL, result.lineResults[0].commissionSource)
        assertEquals(300_00L, result.lineResults[0].autoCommissionPaise)

        assertEquals(600_00L, result.lineResults[1].commissionPaise)
        assertEquals(CommissionRuleSource.MANUAL_OVERRIDE, result.lineResults[1].sourceRule)
        assertEquals(CommissionSource.AUTO, result.lineResults[1].commissionSource)

        assertEquals(700_00L, result.totalCommissionPaise)
    }

    @Test
    fun `per-test manual percent recalculates with price change whereas fixed rupees stays constant`() {
        val percentLine = testNormal.copy(
            originalPricePaise = 500_00L,
            manualCommissionType = CommissionRateType.PERCENT,
            manualCommissionValue = 2000L // 20%
        )
        val fixedLine = testLevel2.copy(
            originalPricePaise = 500_00L,
            manualCommissionType = CommissionRateType.FIXED,
            manualCommissionValue = 100_00L // Rs 100
        )

        val initial = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(percentLine, fixedLine),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(100_00L, initial.lineResults[0].commissionPaise)
        assertEquals(100_00L, initial.lineResults[1].commissionPaise)

        val updatedPrice = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(
                percentLine.copy(originalPricePaise = 800_00L),
                fixedLine.copy(originalPricePaise = 800_00L)
            ),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(160_00L, updatedPrice.lineResults[0].commissionPaise) // 20% of 800
        assertEquals(100_00L, updatedPrice.lineResults[1].commissionPaise) // stays Rs 100
    }

    @Test
    fun `validateLineManualCommission and parseManualRateInput reject negative and over-price values`() {
        val negativeBps = CommissionEngine.parseManualRateInput("-5", CommissionRateType.PERCENT)
        assertEquals(-500L, negativeBps)
        assertEquals(
            CommissionEngine.LineCommissionValidation.Negative,
            CommissionEngine.validateLineManualCommission(500_00L, CommissionRateType.PERCENT, negativeBps!!)
        )

        val overPct = CommissionEngine.parseManualRateInput("110", CommissionRateType.PERCENT)
        assertEquals(11000L, overPct)
        assertTrue(
            CommissionEngine.validateLineManualCommission(500_00L, CommissionRateType.PERCENT, overPct!!)
                is CommissionEngine.LineCommissionValidation.ExceedsPrice
        )

        assertEquals(
            CommissionEngine.LineCommissionValidation.Negative,
            CommissionEngine.validateLineManualCommission(500_00L, CommissionRateType.FIXED, -100L)
        )
        assertTrue(
            CommissionEngine.validateLineManualCommission(500_00L, CommissionRateType.FIXED, 501_00L)
                is CommissionEngine.LineCommissionValidation.ExceedsPrice
        )
        assertEquals(
            CommissionEngine.LineCommissionValidation.Valid,
            CommissionEngine.validateLineManualCommission(500_00L, CommissionRateType.FIXED, 500_00L)
        )
        assertEquals(
            CommissionEngine.LineCommissionValidation.Valid,
            CommissionEngine.validateLineManualCommission(500_00L, CommissionRateType.FIXED, 0L)
        )
        assertNull(CommissionEngine.parseManualRateInput("abc", CommissionRateType.PERCENT))
    }

    @Test
    fun `settings fixed rupee mode works for all 5 commission rules and clamps to line price`() {
        val fixedSettings = CommissionSettingsEntity(
            normalCommissionType = CommissionRateType.FIXED,
            normalFixedPaise = 250_00L,
            level2CommissionType = CommissionRateType.FIXED,
            level2FixedPaise = 550_00L,
            pathologyCommissionType = CommissionRateType.FIXED,
            pathologyFixedPaise = 120_00L,
            xrayCommissionType = CommissionRateType.FIXED,
            xrayFixedPaise = 600_00L // > 400 price -> clamps to 400
        )
        val pathLine = testNormal.copy(
            tempLineId = "p1",
            testId = "cbc",
            department = TestDepartment.PATHOLOGY,
            originalPricePaise = 400_00L
        )
        val xrayLine = testNormal.copy(
            tempLineId = "x1",
            testId = "cxr",
            department = TestDepartment.XRAY,
            originalPricePaise = 400_00L
        )
        val res = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal, testLevel2, pathLine, xrayLine),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = fixedSettings
        )
        assertEquals(250_00L, res.lineResults[0].commissionPaise)
        assertEquals(550_00L, res.lineResults[1].commissionPaise)
        assertEquals(120_00L, res.lineResults[2].commissionPaise)
        assertEquals(400_00L, res.lineResults[3].commissionPaise) // clamped to 400

        // Global fixed fallback when dept/level % is 0
        val globalFixedSettings = CommissionSettingsEntity(
            normalPercentBps = 0,
            level2PercentBps = 0,
            pathologyPercentBps = 0,
            xrayPercentBps = 0,
            globalCommissionType = CommissionRateType.FIXED,
            globalFixedPaise = 175_00L
        )
        val globalRes = CommissionEngine.calculateEntryCommissions(
            doctor = plainDoctor,
            lines = listOf(testNormal),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = globalFixedSettings
        )
        assertEquals(175_00L, globalRes.totalCommissionPaise)
        assertEquals(CommissionRuleSource.GLOBAL_DEFAULT, globalRes.lineResults[0].sourceRule)
    }

    @Test
    fun `self doctor ignores per-test manual commission and yields zero`() {
        val manualLine = testNormal.copy(
            manualCommissionType = CommissionRateType.FIXED,
            manualCommissionValue = 150_00L
        )
        val res = CommissionEngine.calculateEntryCommissions(
            doctor = null,
            lines = listOf(manualLine),
            discountPaise = 0L,
            manualOverrideType = CommissionRateType.NONE,
            manualOverrideValue = 0L,
            doctorTestRates = emptyMap(),
            settings = defaultSettings
        )
        assertEquals(0L, res.totalCommissionPaise)
        assertEquals(CommissionRuleSource.SELF_ZERO, res.lineResults[0].sourceRule)
        assertEquals(CommissionSource.AUTO, res.lineResults[0].commissionSource)
    }
}
