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
        assertEquals(5000, payload.settings?.pathologyPercentBps)
        assertEquals(com.example.data.model.TestDepartment.USG, payload.tests[0].department)

        val pathologyCsv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,pathologyPercentBps,updatedAt
            default,5000,3000,4000,4500,1700000000000
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            d1,Dr. Gupta,9876543210,City Clinic,NONE,0,0,true,1700000000000,1700000000000
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,department,isActive,createdAt,updatedAt
            t_path,CBC,Hematology,30000,NORMAL,PATHOLOGY,true,1700000000000,1700000000000
            ## SECTION:DOCTOR_TEST_RATES
            id,doctorId,testId,commissionType,commissionValue,updatedAt
            ## SECTION:ENTRIES
            id,entryDate,serialNo,patientName,patientAge,patientGender,patientMobile,doctorId,doctorNameSnapshot,totalOriginalPricePaise,discountPaise,finalCollectedPaise,totalCommissionPaise,manualOverrideType,manualOverrideValue,notes,createdAt,updatedAt
            ## SECTION:ENTRY_TESTS
            id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,departmentSnapshot,catalogPricePaise,entryPricePaise,updatedAt
            ## SECTION:ENTRY_COMMISSIONS
            id,entryId,entryTestId,doctorId,sourceRule,rateType,rateValue,basePricePaise,commissionPaise,updatedAt
            ## SECTION:PAYMENTS
            id,doctorId,paymentDate,amountPaise,method,reference,notes,isReversal,reversedPaymentId,createdAt,updatedAt
            ## SECTION:LOCKED_MONTHS
            id,monthKey,lockedAt,updatedAt
            ## SECTION:SERIAL_COUNTERS
            id,entryDate,highestSerial,updatedAt
        """.trimIndent()

        val (_, pathPayload) = CsvBackupManager.parseAndValidate(pathologyCsv)
        assertEquals(4500, pathPayload.settings?.pathologyPercentBps)
        assertEquals(com.example.data.model.TestDepartment.PATHOLOGY, pathPayload.tests[0].department)

        var rejected = false
        try {
            CsvBackupManager.parseAndValidate("WRONG_HEADER\nfoo,bar")
        } catch (_: CsvValidationException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun `exportDoctorCommissionCsv outputs summary and date subtotals`() {
        val doc = com.example.data.local.entity.DoctorEntity(id = "d1", name = "Dr. Sharma", clinic = "Care")
        val report = com.example.domain.DoctorCommissionReport(
            doctor = doc,
            fromDate = "2026-11-01",
            toDate = "2026-11-24",
            departmentFilter = com.example.data.model.DepartmentFilter.ALL,
            totalPatients = 1,
            totalTests = 1,
            totalBilledPaise = 300_00L,
            totalCommissionPaise = 150_00L,
            paidInRangePaise = 0L,
            rangePendingPaise = 150_00L,
            overallPendingPaise = 150_00L,
            departmentSplit = com.example.domain.DepartmentSplitSummary(0, 0L, 0L, 1, 300_00L, 150_00L),
            dateGroupsNewestFirst = listOf(
                com.example.domain.DoctorCommissionDateGroup(
                    dateIso = "2026-11-24",
                    patientCount = 1,
                    testCount = 1,
                    totalBilledPaise = 300_00L,
                    totalCommissionPaise = 150_00L,
                    rows = listOf(
                        com.example.domain.DoctorCommissionPatientRow(
                            entryId = "e1",
                            entryDate = "2026-11-24",
                            serialNo = 1,
                            patientName = "Ramesh",
                            testsSummary = "CBC",
                            testCount = 1,
                            departments = setOf(com.example.data.model.TestDepartment.PATHOLOGY),
                            billedPaise = 300_00L,
                            commissionPaise = 150_00L
                        )
                    )
                )
            ),
            dateGroupsChronological = listOf(
                com.example.domain.DoctorCommissionDateGroup(
                    dateIso = "2026-11-24",
                    patientCount = 1,
                    testCount = 1,
                    totalBilledPaise = 300_00L,
                    totalCommissionPaise = 150_00L,
                    rows = listOf(
                        com.example.domain.DoctorCommissionPatientRow(
                            entryId = "e1",
                            entryDate = "2026-11-24",
                            serialNo = 1,
                            patientName = "Ramesh",
                            testsSummary = "CBC",
                            testCount = 1,
                            departments = setOf(com.example.data.model.TestDepartment.PATHOLOGY),
                            billedPaise = 300_00L,
                            commissionPaise = 150_00L
                        )
                    )
                )
            )
        )
        val csv = CsvBackupManager.exportDoctorCommissionCsv(report)
        assertTrue(csv.contains("Dr. Sharma"))
        assertTrue(csv.contains("Ramesh"))
        assertTrue(csv.contains("SUBTOTAL"))
        assertTrue(csv.contains("CBC"))
    }

    @Test
    fun `money utils formats and parses paise and basis points accurately`() {
        assertEquals(1250_50L, MoneyUtils.parseRupeesToPaise("1250.50"))
        assertEquals(5000, MoneyUtils.parsePercentToBps("50"))
        assertEquals("50%", MoneyUtils.bpsToPercentString(5000))
    }
}
