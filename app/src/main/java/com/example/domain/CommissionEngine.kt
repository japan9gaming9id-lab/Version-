package com.example.domain

import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import kotlin.math.min

/**
 * Pure, deterministic commission calculation engine.
 *
 * Money values are in paise (Long, 100 paise = ₹1).
 * Percentages are in basis points (Int/Long, 50% = 5000, 100% = 10000).
 *
 * Priority order:
 * 1. Manual override on entry (PERCENT or FIXED)
 * 2. Doctor + Test special rate (PERCENT or FIXED)
 * 3. Doctor default (PERCENT or FIXED)
 * 4. Test level / Department % (USG Normal -> normalPercentBps, USG Level 2 -> level2PercentBps, Pathology -> pathologyPercentBps)
 * 5. Global % (globalPercentBps)
 *
 * Self / No Doctor (doctor == null) always produces 0 commission.
 * Discount never reduces commission: calculation always uses original price before discount.
 * Commission for any test/entry never exceeds its original price.
 */
object CommissionEngine {

    data class TestLineInput(
        val tempLineId: String,
        val testId: String?,
        val testName: String,
        val level: TestLevel,
        val originalPricePaise: Long,
        val department: TestDepartment = TestDepartment.USG
    )

    data class TestLineCommissionResult(
        val tempLineId: String,
        val sourceRule: CommissionRuleSource,
        val rateType: CommissionRateType,
        val rateValue: Long,
        val basePricePaise: Long,
        val commissionPaise: Long
    )

    data class EntryCommissionResult(
        val totalOriginalPricePaise: Long,
        val discountPaise: Long,
        val finalCollectedPaise: Long,
        val totalCommissionPaise: Long,
        val lineResults: List<TestLineCommissionResult>
    )

    fun calculateEntryCommissions(
        doctor: DoctorEntity?,
        lines: List<TestLineInput>,
        discountPaise: Long,
        manualOverrideType: CommissionRateType,
        manualOverrideValue: Long,
        doctorTestRates: Map<String, DoctorTestRateEntity>,
        settings: CommissionSettingsEntity
    ): EntryCommissionResult {
        val sanitizedLines = lines.map { line ->
            line.copy(originalPricePaise = line.originalPricePaise.coerceAtLeast(0L))
        }
        val totalOriginalPrice = sanitizedLines.sumOf { it.originalPricePaise }
        val clampedDiscount = discountPaise.coerceIn(0L, totalOriginalPrice)
        val finalCollected = (totalOriginalPrice - clampedDiscount).coerceAtLeast(0L)

        if (sanitizedLines.isEmpty()) {
            return EntryCommissionResult(
                totalOriginalPricePaise = 0L,
                discountPaise = 0L,
                finalCollectedPaise = 0L,
                totalCommissionPaise = 0L,
                lineResults = emptyList()
            )
        }

        // Self / No Doctor -> 0 commission regardless of override/rates
        if (doctor == null) {
            val zeroResults = sanitizedLines.map { line ->
                TestLineCommissionResult(
                    tempLineId = line.tempLineId,
                    sourceRule = CommissionRuleSource.SELF_ZERO,
                    rateType = CommissionRateType.FIXED,
                    rateValue = 0L,
                    basePricePaise = line.originalPricePaise,
                    commissionPaise = 0L
                )
            }
            return EntryCommissionResult(
                totalOriginalPricePaise = totalOriginalPrice,
                discountPaise = clampedDiscount,
                finalCollectedPaise = finalCollected,
                totalCommissionPaise = 0L,
                lineResults = zeroResults
            )
        }

        // Priority 1: Manual override on entry
        if (manualOverrideType == CommissionRateType.PERCENT) {
            val bps = manualOverrideValue.coerceIn(0L, 10000L)
            val results = sanitizedLines.map { line ->
                val comm = percentOf(line.originalPricePaise, bps).coerceIn(0L, line.originalPricePaise)
                TestLineCommissionResult(
                    tempLineId = line.tempLineId,
                    sourceRule = CommissionRuleSource.MANUAL_OVERRIDE,
                    rateType = CommissionRateType.PERCENT,
                    rateValue = bps,
                    basePricePaise = line.originalPricePaise,
                    commissionPaise = comm
                )
            }
            return EntryCommissionResult(
                totalOriginalPricePaise = totalOriginalPrice,
                discountPaise = clampedDiscount,
                finalCollectedPaise = finalCollected,
                totalCommissionPaise = results.sumOf { it.commissionPaise },
                lineResults = results
            )
        }

        if (manualOverrideType == CommissionRateType.FIXED) {
            val targetTotal = manualOverrideValue.coerceIn(0L, totalOriginalPrice)
            val distributed = distributeFixedAcrossLines(sanitizedLines, targetTotal)
            val results = sanitizedLines.mapIndexed { idx, line ->
                val comm = distributed[idx].coerceIn(0L, line.originalPricePaise)
                TestLineCommissionResult(
                    tempLineId = line.tempLineId,
                    sourceRule = CommissionRuleSource.MANUAL_OVERRIDE,
                    rateType = CommissionRateType.FIXED,
                    rateValue = targetTotal,
                    basePricePaise = line.originalPricePaise,
                    commissionPaise = comm
                )
            }
            return EntryCommissionResult(
                totalOriginalPricePaise = totalOriginalPrice,
                discountPaise = clampedDiscount,
                finalCollectedPaise = finalCollected,
                totalCommissionPaise = results.sumOf { it.commissionPaise },
                lineResults = results
            )
        }

        // Per-line resolution for Priority 2 -> 3 -> 4 -> 5
        val lineResults = sanitizedLines.map { line ->
            val specialRate = line.testId?.let { doctorTestRates[it] }
            when {
                // Priority 2: Doctor + Test special rate
                specialRate != null && specialRate.commissionType != CommissionRateType.NONE -> {
                    computeLineFromRule(
                        line = line,
                        sourceRule = CommissionRuleSource.DOCTOR_TEST_RATE,
                        rateType = specialRate.commissionType,
                        rateValue = specialRate.commissionValue
                    )
                }
                // Priority 3: Doctor default commission
                doctor.defaultCommissionType != CommissionRateType.NONE -> {
                    computeLineFromRule(
                        line = line,
                        sourceRule = CommissionRuleSource.DOCTOR_DEFAULT,
                        rateType = doctor.defaultCommissionType,
                        rateValue = doctor.defaultCommissionValue
                    )
                }
                // Priority 4: Department / Test Level %
                else -> {
                    val deptOrLevelBps = when (line.department) {
                        TestDepartment.PATHOLOGY -> settings.pathologyPercentBps
                        TestDepartment.XRAY -> settings.xrayPercentBps
                        TestDepartment.USG -> when (line.level) {
                            TestLevel.NORMAL -> settings.normalPercentBps
                            TestLevel.LEVEL_2 -> settings.level2PercentBps
                        }
                    }
                    if (deptOrLevelBps > 0) {
                        computeLineFromRule(
                            line = line,
                            sourceRule = CommissionRuleSource.TEST_LEVEL,
                            rateType = CommissionRateType.PERCENT,
                            rateValue = deptOrLevelBps.toLong()
                        )
                    } else {
                        // Priority 5: Global fallback %
                        computeLineFromRule(
                            line = line,
                            sourceRule = CommissionRuleSource.GLOBAL_DEFAULT,
                            rateType = CommissionRateType.PERCENT,
                            rateValue = settings.globalPercentBps.toLong()
                        )
                    }
                }
            }
        }

        return EntryCommissionResult(
            totalOriginalPricePaise = totalOriginalPrice,
            discountPaise = clampedDiscount,
            finalCollectedPaise = finalCollected,
            totalCommissionPaise = lineResults.sumOf { it.commissionPaise },
            lineResults = lineResults
        )
    }

    private fun computeLineFromRule(
        line: TestLineInput,
        sourceRule: CommissionRuleSource,
        rateType: CommissionRateType,
        rateValue: Long
    ): TestLineCommissionResult {
        val price = line.originalPricePaise.coerceAtLeast(0L)
        val rawCommission = when (rateType) {
            CommissionRateType.PERCENT -> percentOf(price, rateValue.coerceIn(0L, 10000L))
            CommissionRateType.FIXED -> rateValue.coerceAtLeast(0L)
            CommissionRateType.NONE -> 0L
        }
        val clampedCommission = min(rawCommission, price).coerceAtLeast(0L)
        return TestLineCommissionResult(
            tempLineId = line.tempLineId,
            sourceRule = sourceRule,
            rateType = rateType,
            rateValue = rateValue,
            basePricePaise = price,
            commissionPaise = clampedCommission
        )
    }

    private fun distributeFixedAcrossLines(
        lines: List<TestLineInput>,
        targetTotalPaise: Long
    ): List<Long> {
        val totalPrice = lines.sumOf { it.originalPricePaise }
        if (totalPrice <= 0L || targetTotalPaise <= 0L) {
            return List(lines.size) { 0L }
        }
        val allocations = MutableList(lines.size) { idx ->
            val linePrice = lines[idx].originalPricePaise
            ((targetTotalPaise * linePrice) / totalPrice).coerceIn(0L, linePrice)
        }
        var remainder = targetTotalPaise - allocations.sum()
        var idx = 0
        while (remainder > 0L && idx < lines.size) {
            val room = lines[idx].originalPricePaise - allocations[idx]
            if (room > 0L) {
                val add = min(room, remainder)
                allocations[idx] += add
                remainder -= add
            }
            idx++
        }
        return allocations
    }

    fun percentOf(amountPaise: Long, bps: Long): Long {
        if (amountPaise <= 0L || bps <= 0L) return 0L
        return (amountPaise * bps + 5000L) / 10000L
    }
}
