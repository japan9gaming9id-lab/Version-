package com.example

import com.example.domain.DateInputError
import com.example.domain.DateUtils
import com.example.domain.DateValidationResult
import com.example.ui.components.DateDdMmYyyyVisualTransformation
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DateInputValidationTest {

    private val refToday: LocalDate = LocalDate.of(2026, 11, 24)

    @Test
    fun `auto format of digits inserts slashes DD MM YYYY and caps at 8 digits`() {
        assertEquals("", DateUtils.formatDateDigitsForDisplay(""))
        assertEquals("2", DateUtils.formatDateDigitsForDisplay("2"))
        assertEquals("24", DateUtils.formatDateDigitsForDisplay("24"))
        assertEquals("24/1", DateUtils.formatDateDigitsForDisplay("241"))
        assertEquals("24/11", DateUtils.formatDateDigitsForDisplay("2411"))
        assertEquals("24/11/2", DateUtils.formatDateDigitsForDisplay("24112"))
        assertEquals("24/11/2026", DateUtils.formatDateDigitsForDisplay("24112026"))
        assertEquals("24112026", DateUtils.filterDateDigits("24/11/2026-99"))
        assertEquals("24/11/2026", DateUtils.formatDateDigitsForDisplay("2411202699"))
    }

    @Test
    fun `visual transformation offset mapping stays in bounds for every digit length`() {
        val vt = DateDdMmYyyyVisualTransformation()
        val samples = listOf("", "2", "24", "241", "2411", "24112", "24112026")
        samples.forEach { raw ->
            val result = vt.filter(AnnotatedString(raw))
            for (o in 0..raw.length) {
                val t = result.offsetMapping.originalToTransformed(o)
                assertTrue("o=$o mapped to $t for '$raw'", t in 0..result.text.length)
            }
            for (t in 0..result.text.length) {
                val o = result.offsetMapping.transformedToOriginal(t)
                assertTrue("t=$t mapped to $o for '${result.text}'", o in 0..raw.length)
            }
        }
    }

    @Test
    fun `valid dates and leap day parse to exact ISO format`() {
        val res = DateUtils.validateDateDigits("24112026", today = refToday, allowFutureDates = false)
        assertTrue(res is DateValidationResult.Valid)
        val valid = res as DateValidationResult.Valid
        assertEquals("2026-11-24", valid.isoDate)
        assertEquals(LocalDate.of(2026, 11, 24), valid.localDate)

        val leap = DateUtils.validateDateDigits("29022024", today = refToday, allowFutureDates = false)
        assertTrue(leap is DateValidationResult.Valid)
        assertEquals("2024-02-29", (leap as DateValidationResult.Valid).isoDate)
    }

    @Test
    fun `invalid calendar dates like 31 02 and non-leap 29 02 are rejected`() {
        val feb31 = DateUtils.validateDateDigits("31022026", today = refToday, allowFutureDates = true)
        assertEquals(DateValidationResult.Invalid(DateInputError.INVALID_DATE), feb31)

        val nonLeapFeb29 = DateUtils.validateDateDigits("29022026", today = refToday, allowFutureDates = true)
        assertEquals(DateValidationResult.Invalid(DateInputError.INVALID_DATE), nonLeapFeb29)

        val badMonth = DateUtils.validateDateDigits("15132026", today = refToday, allowFutureDates = true)
        assertEquals(DateValidationResult.Invalid(DateInputError.INVALID_DATE), badMonth)

        val zeroDay = DateUtils.validateDateDigits("00112026", today = refToday, allowFutureDates = true)
        assertEquals(DateValidationResult.Invalid(DateInputError.INVALID_DATE), zeroDay)
    }

    @Test
    fun `incomplete digit input returns INCOMPLETE error`() {
        listOf("", "2", "24", "2411", "2411202").forEach { input ->
            assertEquals(
                DateValidationResult.Invalid(DateInputError.INCOMPLETE),
                DateUtils.validateDateDigits(input, today = refToday)
            )
        }
    }

    @Test
    fun `future date is rejected when allowFutureDates is false and allowed when true`() {
        val blocked = DateUtils.validateDateDigits("25112026", today = refToday, allowFutureDates = false)
        assertEquals(DateValidationResult.Invalid(DateInputError.FUTURE_DATE), blocked)

        val allowed = DateUtils.validateDateDigits("25112026", today = refToday, allowFutureDates = true)
        assertEquals(
            DateValidationResult.Valid(LocalDate.of(2026, 11, 25), "2026-11-25"),
            allowed
        )
    }

    @Test
    fun `locked month date returns MONTH_LOCKED error`() {
        val locked = DateUtils.validateDateDigits(
            digitsInput = "15102026",
            today = refToday,
            allowFutureDates = false,
            lockedMonthKeys = setOf("2026-10")
        )
        assertEquals(DateValidationResult.Invalid(DateInputError.MONTH_LOCKED), locked)
    }

    @Test
    fun `iso converts cleanly to DDMMYYYY digits`() {
        assertEquals("24112026", DateUtils.isoToDdMmYyyyDigits("2026-11-24"))
        assertEquals("24/11/2026", DateUtils.isoToDdMmYyyyDisplay("2026-11-24"))
    }
}
