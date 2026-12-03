package com.example.domain

import com.example.data.local.entity.CommissionSettingsEntity
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.DoctorTestRateEntity
import com.example.data.model.CommissionRateType
import com.example.data.model.CommissionRuleSource
import com.example.data.model.CommissionSource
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
 * 1. Per-test manual commission (PERCENT or FIXED)
 * 2. Manual override on entry (PERCENT or FIXED)
 * 3. Doctor + Test special rate (PERCENT or FIXED)
 * 4. Doctor default (PERCENT or FIXED)
 * 5. Test level / Department % or fixed ₹
 * 6. Global % or fixed ₹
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
        val department: TestDepartment = TestDepartment.USG,
        val manualCommissionType: CommissionRateType = CommissionRateType.NONE,
        val manualCommissionValue: Long = 0L
    )

    data class TestLineCommissionResult(
        val tempLineId: String,
        val sourceRule: CommissionRuleSource,
        val rateType: CommissionRateType,
        val rateValue: Long,
        val basePricePaise: Long,
        val commissionPaise: Long,
        val commissionSource: CommissionSource = CommissionSource.AUTO,
        val autoCommissionPaise: Long = commissionPaise
    )

    data class EntryCommissionResult(
        val totalOriginalPricePaise: Long,
        val discountPaise: Long,
        val finalCollectedPaise: Long,
        val totalCommissionPaise: Long,
        val lineResults: List<TestLineCommissionResult>
    )

    sealed class LineCommissionValidation {
        data object Valid : LineCommissionValidation()
        data object Negative : LineCommissionValidation()
        data class ExceedsPrice(val commissionPaise: Long, val pricePaise: Long) : LineCommissionValidation()
    }

    fun computeManualLineCommissionPaise(
        pricePaise: Long,
        manualType: CommissionRateType,
        manualValue: Long
    ): Long {
        val safePrice = pricePaise.coerceAtLeast(0L)
        return when (manualType) {
            CommissionRateType.FIXED -> manualValue
            CommissionRateType.PERCENT -> percentOf(safePrice, manualValue)
            CommissionRateType.NONE -> 0L
        }
    }

    fun validateLineManualCommission(
        pricePaise: Long,
        manualType: CommissionRateType,
        manualValue: Long
    ): LineCommissionValidation {
        if (manualType == CommissionRateType.NONE) return LineCommissionValidation.Valid
        if (manualValue < 0L) return LineCommissionValidation.Negative
        val safePrice = pricePaise.coerceAtLeast(0L)
        val computed = computeManualLineCommissionPaise(safePrice, manualType, manualValue)
        return when {
            computed < 0L -> LineCommissionValidation.Negative
            computed > safePrice -> LineCommissionValidation.ExceedsPrice(computed, safePrice)
            manualType == CommissionRateType.PERCENT && manualValue > 10000L ->
                LineCommissionValidation.ExceedsPrice(computed, safePrice)
            else -> LineCommissionValidation.Valid
        }
    }

    fun parseManualRateInput(
        inputText: String,
        rateType: CommissionRateType
    ): Long? {
        return when (rateType) {
            CommissionRateType.NONE -> 0L
            CommissionRateType.FIXED -> MoneyUtils.parseRupeesToPaise(inputText)
            CommissionRateType.PERCENT -> {
                val cleaned = inputText.trim().replace("%", "")
                if (cleaned.isEmpty()) return null
                val d = cleaned.toDoubleOrNull() ?: return null
                if (d.isNaN() || d.isInfinite()) return null
                kotlin.math.round(d * 100.0).toLong()
            }
        }
    }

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
                    commissionPaise = 0L,
                    commissionSource = CommissionSource.AUTO,
                    autoCommissionPaise = 0L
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

        // First compute auto/override results (Priority 2 -> 3 -> 4 -> 5 -> 6) so each line also
        // remembers what its automatic commission would have been (used for hints and audit logs).
        val autoResults: List<TestLineCommissionResult> = when (manualOverrideType) {
            CommissionRateType.PERCENT -> {
                val bps = manualOverrideValue.coerceIn(0L, 10000L)
                sanitizedLines.map { line ->
                    val comm = percentOf(line.originalPricePaise, bps).coerceIn(0L, line.originalPricePaise)
                    TestLineCommissionResult(
                        tempLineId = line.tempLineId,
                        sourceRule = CommissionRuleSource.MANUAL_OVERRIDE,
                        rateType = CommissionRateType.PERCENT,
                        rateValue = bps,
                        basePricePaise = line.originalPricePaise,
                        commissionPaise = comm,
                        commissionSource = CommissionSource.AUTO,
                        autoCommissionPaise = comm
                    )
                }
            }
            CommissionRateType.FIXED -> {
                val targetTotal = manualOverrideValue.coerceIn(0L, totalOriginalPrice)
                val distributed = distributeFixedAcrossLines(sanitizedLines, targetTotal)
                sanitizedLines.mapIndexed { idx, line ->
                    val comm = distributed[idx].coerceIn(0L, line.originalPricePaise)
                    TestLineCommissionResult(
                        tempLineId = line.tempLineId,
                        sourceRule = CommissionRuleSource.MANUAL_OVERRIDE,
                        rateType = CommissionRateType.FIXED,
                        rateValue = targetTotal,
                        basePricePaise = line.originalPricePaise,
                        commissionPaise = comm,
                        commissionSource = CommissionSource.AUTO,
                        autoCommissionPaise = comm
                    )
                }
            }
            CommissionRateType.NONE -> {
                sanitizedLines.map { line ->
                    resolveAutomaticLine(line, doctor, doctorTestRates, settings)
                }
            }
        }

        // Priority 1: Apply per-test manual commission where specified
        val finalResults = sanitizedLines.mapIndexed { idx, line ->
            val autoRes = autoResults[idx]
            if (line.manualCommissionType != CommissionRateType.NONE) {
                val clampedValue = when (line.manualCommissionType) {
                    CommissionRateType.PERCENT -> line.manualCommissionValue.coerceIn(0L, 10000L)
                    CommissionRateType.FIXED -> line.manualCommissionValue.coerceAtLeast(0L)
                    CommissionRateType.NONE -> 0L
                }
                val rawComm = when (line.manualCommissionType) {
                    CommissionRateType.PERCENT -> percentOf(line.originalPricePaise, clampedValue)
                    CommissionRateType.FIXED -> clampedValue
                    CommissionRateType.NONE -> 0L
                }
                val finalComm = min(rawComm, line.originalPricePaise).coerceAtLeast(0L)
                TestLineCommissionResult(
                    tempLineId = line.tempLineId,
                    sourceRule = CommissionRuleSource.MANUAL_LINE,
                    rateType = line.manualCommissionType,
                    rateValue = clampedValue,
                    basePricePaise = line.originalPricePaise,
                    commissionPaise = finalComm,
                    commissionSource = CommissionSource.MANUAL,
                    autoCommissionPaise = autoRes.commissionPaise
                )
            } else {
                autoRes
            }
        }

        return EntryCommissionResult(
            totalOriginalPricePaise = totalOriginalPrice,
            discountPaise = clampedDiscount,
            finalCollectedPaise = finalCollected,
            totalCommissionPaise = finalResults.sumOf { it.commissionPaise },
            lineResults = finalResults
        )
    }

    private fun resolveAutomaticLine(
        line: TestLineInput,
        doctor: DoctorEntity,
        doctorTestRates: Map<String, DoctorTestRateEntity>,
        settings: CommissionSettingsEntity
    ): TestLineCommissionResult {
        val specialRate = line.testId?.let { doctorTestRates[it] }
        return when {
            // Priority 3: Doctor + Test special rate
            specialRate != null && specialRate.commissionType != CommissionRateType.NONE -> {
                computeLineFromRule(
                    line = line,
                    sourceRule = CommissionRuleSource.DOCTOR_TEST_RATE,
                    rateType = specialRate.commissionType,
                    rateValue = specialRate.commissionValue
                )
            }
            // Priority 4: Doctor default commission
            doctor.defaultCommissionType != CommissionRateType.NONE -> {
                computeLineFromRule(
                    line = line,
                    sourceRule = CommissionRuleSource.DOCTOR_DEFAULT,
                    rateType = doctor.defaultCommissionType,
                    rateValue = doctor.defaultCommissionValue
                )
            }
            // Priority 5: Department / Test Level % or Fixed ₹
            else -> {
                val (deptType, deptValue) = resolveDeptOrLevelRule(line, settings)
                if (deptType == CommissionRateType.FIXED || deptValue > 0L) {
                    computeLineFromRule(
                        line = line,
                        sourceRule = CommissionRuleSource.TEST_LEVEL,
                        rateType = deptType,
                        rateValue = deptValue
                    )
                } else {
                    // Priority 6: Global fallback % or Fixed ₹
                    val (globalType, globalValue) = resolveGlobalRule(settings)
                    computeLineFromRule(
                        line = line,
                        sourceRule = CommissionRuleSource.GLOBAL_DEFAULT,
                        rateType = globalType,
                        rateValue = globalValue
                    )
                }
            }
        }
    }

    private fun resolveDeptOrLevelRule(
        line: TestLineInput,
        settings: CommissionSettingsEntity
    ): Pair<CommissionRateType, Long> {
        return when (line.department) {
            TestDepartment.PATHOLOGY -> {
                if (settings.pathologyCommissionType == CommissionRateType.FIXED) {
                    CommissionRateType.FIXED to settings.pathologyFixedPaise.coerceAtLeast(0L)
                } else {
                    CommissionRateType.PERCENT to settings.pathologyPercentBps.toLong().coerceAtLeast(0L)
                }
            }
            TestDepartment.XRAY -> {
                if (settings.xrayCommissionType == CommissionRateType.FIXED) {
                    CommissionRateType.FIXED to settings.xrayFixedPaise.coerceAtLeast(0L)
                } else {
                    CommissionRateType.PERCENT to settings.xrayPercentBps.toLong().coerceAtLeast(0L)
                }
            }
            TestDepartment.USG -> when (line.level) {
                TestLevel.NORMAL -> {
                    if (settings.normalCommissionType == CommissionRateType.FIXED) {
                        CommissionRateType.FIXED to settings.normalFixedPaise.coerceAtLeast(0L)
                    } else {
                        CommissionRateType.PERCENT to settings.normalPercentBps.toLong().coerceAtLeast(0L)
                    }
                }
                TestLevel.LEVEL_2 -> {
                    if (settings.level2CommissionType == CommissionRateType.FIXED) {
                        CommissionRateType.FIXED to settings.level2FixedPaise.coerceAtLeast(0L)
                    } else {
                        CommissionRateType.PERCENT to settings.level2PercentBps.toLong().coerceAtLeast(0L)
                    }
                }
            }
        }
    }

    private fun resolveGlobalRule(settings: CommissionSettingsEntity): Pair<CommissionRateType, Long> {
        return if (settings.globalCommissionType == CommissionRateType.FIXED) {
            CommissionRateType.FIXED to settings.globalFixedPaise.coerceAtLeast(0L)
        } else {
            CommissionRateType.PERCENT to settings.globalPercentBps.toLong().coerceAtLeast(0L)
        }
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
            commissionPaise = clampedCommission,
            commissionSource = CommissionSource.AUTO,
            autoCommissionPaise = clampedCommission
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
