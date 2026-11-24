package com.example

import com.example.backup.CsvBackupManager
import com.example.backup.CsvValidationException
import com.example.domain.MoneyUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvBackupValidationTest {

    @Test
    fun `csv encode and parse preserves commas quotes and unicode hindi`() {
        val original = listOf("Dr. \"R.K.\" Verma", "USG, Whole Abdomen", "मेडिको अल्ट्रासाउंड")
        val encoded = CsvBackupManager.encodeRow(original)
        val decoded = CsvBackupManager.parseCsvRecords(encoded)
        assertEquals(1, decoded.size)
        assertEquals(original, decoded[0])
    }

    @Test
    fun `parseAndValidate parses valid v1 backup and rejects corrupt header`() {
        val validCsv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,updatedAt
            default,5000,3000,4000,1700000000000
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            d1,Dr. Gupta,9876543210,City Clinic,NONE,0,0,true,1700000000000,1700000000000
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,isActive,createdAt,updatedAt
            t1,USG Abdomen,Abdomen,90000,NORMAL,true,1700000000000,1700000000000
            ## SECTION:DOCTOR_TEST_RATES
            id,doctorId,testId,commissionType,commissionValue,updatedAt
            ## SECTION:ENTRIES
            id,entryDate,serialNo,patientName,patientAge,patientGender,patientMobile,doctorId,doctorNameSnapshot,totalOriginalPricePaise,discountPaise,finalCollectedPaise,totalCommissionPaise,manualOverrideType,manualOverrideValue,notes,createdAt,updatedAt
            ## SECTION:ENTRY_TESTS
            id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,catalogPricePaise,entryPricePaise,updatedAt
            ## SECTION:ENTRY_COMMISSIONS
            id,entryId,entryTestId,doctorId,sourceRule,rateType,rateValue,basePricePaise,commissionPaise,updatedAt
            ## SECTION:PAYMENTS
            id,doctorId,paymentDate,amountPaise,method,reference,notes,isReversal,reversedPaymentId,createdAt,updatedAt
            ## SECTION:LOCKED_MONTHS
            id,monthKey,lockedAt,updatedAt
            lm1,2026-10,1700000000000,1700000000000
            ## SECTION:SERIAL_COUNTERS
            id,entryDate,highestSerial,updatedAt
        """.trimIndent()

        val (counts, payload) = CsvBackupManager.parseAndValidate(validCsv)
        assertEquals(1, counts.doctorsCount)
        assertEquals(1, counts.testsCount)
        assertEquals(1, counts.lockedMonthsCount)
        assertEquals("2026-10", payload.lockedMonths[0].monthKey)

        var rejected = false
        try {
            CsvBackupManager.parseAndValidate("WRONG_HEADER\nfoo,bar")
        } catch (_: CsvValidationException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun `money utils formats and parses paise and basis points accurately`() {
        assertEquals(1250_50L, MoneyUtils.parseRupeesToPaise("1250.50"))
        assertEquals(5000, MoneyUtils.parsePercentToBps("50"))
        assertEquals("50%", MoneyUtils.bpsToPercentString(5000))
    }
}
