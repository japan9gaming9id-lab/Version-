package com.example.domain

import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object MoneyUtils {
    private val indianLocale = Locale.Builder().setLanguage("en").setRegion("IN").build()

    fun formatPaise(paise: Long, includeSymbol: Boolean = true): String {
        val negative = paise < 0L
        val absPaise = abs(paise)
        val rupees = absPaise / 100
        val remPaise = absPaise % 100
        val intFmt = NumberFormat.getIntegerInstance(indianLocale).format(rupees)
        val body = if (remPaise == 0L) {
            intFmt
        } else {
            "$intFmt.${remPaise.toString().padStart(2, '0')}"
        }
        val prefix = buildString {
            if (negative) append("-")
            if (includeSymbol) append("₹")
        }
        return "$prefix$body"
    }

    fun paiseToEditableRupees(paise: Long): String {
        if (paise == 0L) return "0"
        val whole = paise / 100
        val frac = abs(paise % 100)
        return if (frac == 0L) {
            whole.toString()
        } else {
            "$whole.${frac.toString().padStart(2, '0').trimEnd('0')}"
        }
    }

    fun parseRupeesToPaise(input: String): Long? {
        val cleaned = input.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        val doubleVal = cleaned.toDoubleOrNull() ?: return null
        if (doubleVal.isNaN() || doubleVal.isInfinite()) return null
        return (doubleVal * 100.0).roundToLong()
    }

    fun bpsToPercentString(bps: Int): String = bpsToPercentString(bps.toLong())

    fun bpsToPercentString(bps: Long): String {
        val whole = bps / 100
        val frac = abs(bps % 100)
        return if (frac == 0L) {
            "$whole%"
        } else {
            "$whole.${frac.toString().padStart(2, '0').trimEnd('0')}%"
        }
    }

    fun bpsToEditablePercent(bps: Int): String {
        val whole = bps / 100
        val frac = abs(bps % 100)
        return if (frac == 0) {
            whole.toString()
        } else {
            "$whole.${frac.toString().padStart(2, '0').trimEnd('0')}"
        }
    }

    fun parsePercentToBps(input: String): Int? {
        val cleaned = input.trim().replace("%", "")
        if (cleaned.isEmpty()) return null
        val value = cleaned.toDoubleOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        return (value * 100.0).roundToLong().toInt().coerceIn(0, 10000)
    }

    fun formatPendingOrOverpaid(
        pendingPaise: Long,
        compact: Boolean = false,
        includeSymbol: Boolean = true
    ): String {
        return when {
            pendingPaise < 0L -> {
                val absAmount = formatPaise(-pendingPaise, includeSymbol = includeSymbol)
                if (compact) "Overpaid $absAmount" else "Overpaid / Advance $absAmount"
            }
            pendingPaise > 0L -> "Pending ${formatPaise(pendingPaise, includeSymbol = includeSymbol)}"
            else -> if (compact) formatPaise(0L, includeSymbol = includeSymbol) else "Settled (${formatPaise(0L, includeSymbol = includeSymbol)})"
        }
    }

    fun formatBalanceCell(
        pendingPaise: Long,
        compact: Boolean = true,
        includeSymbol: Boolean = true
    ): String {
        return if (pendingPaise < 0L) {
            val absAmount = formatPaise(-pendingPaise, includeSymbol = includeSymbol)
            if (compact) "Overpaid $absAmount" else "Overpaid / Advance $absAmount"
        } else {
            formatPaise(pendingPaise, includeSymbol = includeSymbol)
        }
    }

    fun pendingLabelFor(
        pendingPaise: Long,
        pendingLabel: String,
        compact: Boolean = false
    ): String {
        return if (pendingPaise < 0L) {
            if (compact) "Overpaid" else "Overpaid / Advance"
        } else {
            pendingLabel
        }
    }
}

enum class DateInputError {
    INCOMPLETE,
    INVALID_DATE,
    FUTURE_DATE,
    MONTH_LOCKED
}

sealed class DateValidationResult {
    data class Valid(val localDate: LocalDate, val isoDate: String) : DateValidationResult()
    data class Invalid(val error: DateInputError) : DateValidationResult()
}

object DateUtils {
    private val isoDateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val ddMmYyyyDigitsFormatter = DateTimeFormatter.ofPattern("ddMMyyyy", Locale.ENGLISH)
    private val ddMmYyyySlashFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH)
    private val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

    fun todayIso(): String = LocalDate.now().format(isoDateFormatter)

    fun currentMonthKey(): String = YearMonth.now().toString() // yyyy-MM

    fun monthKeyOf(dateIso: String): String =
        if (dateIso.length >= 7) dateIso.substring(0, 7) else currentMonthKey()

    fun filterDateDigits(input: String): String = input.filter(Char::isDigit).take(8)

    fun formatDateDigitsForDisplay(digitsInput: String): String {
        val digits = filterDateDigits(digitsInput)
        return buildString {
            digits.forEachIndexed { index, ch ->
                append(ch)
                if (index == 1 && digits.length > 2) append('/')
                if (index == 3 && digits.length > 4) append('/')
            }
        }
    }

    fun isoToDdMmYyyyDigits(dateIso: String): String = try {
        LocalDate.parse(dateIso, isoDateFormatter).format(ddMmYyyyDigitsFormatter)
    } catch (_: Exception) {
        ""
    }

    fun isoToDdMmYyyyDisplay(dateIso: String): String = try {
        LocalDate.parse(dateIso, isoDateFormatter).format(ddMmYyyySlashFormatter)
    } catch (_: Exception) {
        dateIso
    }

    fun validateDateDigits(
        digitsInput: String,
        today: LocalDate = LocalDate.now(),
        allowFutureDates: Boolean = false,
        lockedMonthKeys: Set<String> = emptySet()
    ): DateValidationResult {
        val digits = filterDateDigits(digitsInput)
        if (digits.length < 8) {
            return DateValidationResult.Invalid(DateInputError.INCOMPLETE)
        }
        val day = digits.substring(0, 2).toIntOrNull()
            ?: return DateValidationResult.Invalid(DateInputError.INVALID_DATE)
        val month = digits.substring(2, 4).toIntOrNull()
            ?: return DateValidationResult.Invalid(DateInputError.INVALID_DATE)
        val year = digits.substring(4, 8).toIntOrNull()
            ?: return DateValidationResult.Invalid(DateInputError.INVALID_DATE)
        if (year < 1900 || year > 2100) {
            return DateValidationResult.Invalid(DateInputError.INVALID_DATE)
        }
        val parsed = try {
            LocalDate.of(year, month, day)
        } catch (_: Exception) {
            return DateValidationResult.Invalid(DateInputError.INVALID_DATE)
        }
        if (!allowFutureDates && parsed.isAfter(today)) {
            return DateValidationResult.Invalid(DateInputError.FUTURE_DATE)
        }
        val iso = parsed.format(isoDateFormatter)
        if (lockedMonthKeys.contains(monthKeyOf(iso))) {
            return DateValidationResult.Invalid(DateInputError.MONTH_LOCKED)
        }
        return DateValidationResult.Valid(parsed, iso)
    }

    fun formatDisplayDate(dateIso: String): String = try {
        LocalDate.parse(dateIso, isoDateFormatter).format(displayFormatter)
    } catch (_: Exception) {
        dateIso
    }

    fun formatMonthKey(monthKey: String): String = try {
        YearMonth.parse(monthKey).format(monthFormatter)
    } catch (_: Exception) {
        monthKey
    }

    fun lastNDaysIso(days: Int, endDate: LocalDate = LocalDate.now()): List<String> {
        return (days - 1 downTo 0).map { offset ->
            endDate.minusDays(offset.toLong()).format(isoDateFormatter)
        }
    }

    fun lastNMonthsKeys(months: Int, endMonth: YearMonth = YearMonth.now()): List<String> {
        return (months - 1 downTo 0).map { offset ->
            endMonth.minusMonths(offset.toLong()).toString()
        }
    }
}
