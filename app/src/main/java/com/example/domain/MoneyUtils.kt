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
}

object DateUtils {
    private val isoDateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
    private val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

    fun todayIso(): String = LocalDate.now().format(isoDateFormatter)

    fun currentMonthKey(): String = YearMonth.now().toString() // yyyy-MM

    fun monthKeyOf(dateIso: String): String =
        if (dateIso.length >= 7) dateIso.substring(0, 7) else currentMonthKey()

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
