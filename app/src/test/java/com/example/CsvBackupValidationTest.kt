package com.example

import com.example.backup.CsvBackupManager
import com.example.backup.CsvValidationException
import com.example.domain.MoneyUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            d2,Saddam Seikh,,,PERCENT,5000,0,true,1700000000000,1700000000000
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
        assertEquals(2, counts.doctorsCount)
        assertEquals("", payload.doctors[1].clinic)
        assertEquals(com.example.data.model.CommissionRateType.PERCENT, payload.doctors[1].defaultCommissionType)
        assertEquals(5000L, payload.doctors[1].defaultCommissionValue)
        assertEquals(1, counts.testsCount)
        assertEquals(1, counts.lockedMonthsCount)
        assertEquals("2026-10", payload.lockedMonths[0].monthKey)
        assertEquals(5000, payload.settings?.pathologyPercentBps)
        assertEquals(true, payload.settings?.autoPayOnEntrySave)
        assertEquals(com.example.data.model.PaymentMethod.CASH, payload.settings?.autoPayMethod)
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
        assertEquals(3000, pathPayload.settings?.xrayPercentBps)
        assertEquals(com.example.data.model.TestDepartment.PATHOLOGY, pathPayload.tests[0].department)

        val xrayCsv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,pathologyPercentBps,xrayPercentBps,updatedAt
            default,5000,3000,4000,3000,2500,1700000000000
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            d1,Dr. Gupta,9876543210,City Clinic,NONE,0,0,true,1700000000000,1700000000000
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,department,isActive,createdAt,updatedAt
            t_xray,HEAD AP,X-Ray,40000,NORMAL,XRAY,true,1700000000000,1700000000000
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
        val (_, xrayPayload) = CsvBackupManager.parseAndValidate(xrayCsv)
        assertEquals(2500, xrayPayload.settings?.xrayPercentBps)
        assertEquals(true, xrayPayload.settings?.autoPayOnEntrySave)
        assertEquals(com.example.data.model.PaymentMethod.CASH, xrayPayload.settings?.autoPayMethod)
        assertEquals(com.example.data.model.TestDepartment.XRAY, xrayPayload.tests[0].department)

        val autoPayCsv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,pathologyPercentBps,xrayPercentBps,autoPayOnEntrySave,autoPayMethod,updatedAt
            default,5000,3000,4000,3000,3000,false,UPI,1700000000000
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            d1,Dr. Gupta,9876543210,City Clinic,NONE,0,0,true,1700000000000,1700000000000
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,department,isActive,createdAt,updatedAt
            ## SECTION:DOCTOR_TEST_RATES
            id,doctorId,testId,commissionType,commissionValue,updatedAt
            ## SECTION:ENTRIES
            id,entryDate,serialNo,patientName,patientAge,patientGender,patientMobile,doctorId,doctorNameSnapshot,totalOriginalPricePaise,discountPaise,finalCollectedPaise,totalCommissionPaise,manualOverrideType,manualOverrideValue,notes,createdAt,updatedAt
            ## SECTION:ENTRY_TESTS
            id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,departmentSnapshot,catalogPricePaise,entryPricePaise,updatedAt
            ## SECTION:ENTRY_COMMISSIONS
            id,entryId,entryTestId,doctorId,sourceRule,rateType,rateValue,basePricePaise,commissionPaise,updatedAt
            ## SECTION:PAYMENTS
            id,doctorId,paymentDate,amountPaise,method,reference,notes,isReversal,reversedPaymentId,entryId,source,createdAt,updatedAt
            p1,d1,2026-11-25,40000,UPI,AUTO #1 Ramesh,,false,,entry-1,AUTO,1700000000000,1700000000000
            p2,d1,2026-11-24,20000,CASH,Manual pay,,false,,,MANUAL,1700000000000,1700000000000
            ## SECTION:LOCKED_MONTHS
            id,monthKey,lockedAt,updatedAt
            ## SECTION:SERIAL_COUNTERS
            id,entryDate,highestSerial,updatedAt
        """.trimIndent()
        val (_, autoPayload) = CsvBackupManager.parseAndValidate(autoPayCsv)
        assertEquals(false, autoPayload.settings?.autoPayOnEntrySave)
        assertEquals(com.example.data.model.PaymentMethod.UPI, autoPayload.settings?.autoPayMethod)
        assertEquals(2, autoPayload.payments.size)
        assertEquals("entry-1", autoPayload.payments[0].entryId)
        assertEquals(com.example.data.model.PaymentSource.AUTO, autoPayload.payments[0].source)
        assertEquals(null, autoPayload.payments[1].entryId)
        assertEquals(com.example.data.model.PaymentSource.MANUAL, autoPayload.payments[1].source)

        var rejected = false
        try {
            CsvBackupManager.parseAndValidate("WRONG_HEADER\nfoo,bar")
        } catch (_: CsvValidationException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun `exportDoctorCommissionCsv outputs 6 columns without Day Sr or Date Subtotal and ends with GRAND TOTAL`() {
        val doc = com.example.data.local.entity.DoctorEntity(id = "d1", name = "Dr. Sharma", clinic = "Care")
        val row1 = com.example.domain.DoctorCommissionPatientRow(
            entryId = "e1",
            entryDate = "2026-11-23",
            serialNo = 2,
            runningSerialNo = 1,
            patientName = "Ramesh",
            testsSummary = "CBC",
            testCount = 1,
            departments = setOf(com.example.data.model.TestDepartment.PATHOLOGY),
            billedPaise = 400_00L,
            commissionPaise = 120_00L
        )
        val row2 = com.example.domain.DoctorCommissionPatientRow(
            entryId = "e2",
            entryDate = "2026-11-24",
            serialNo = 1,
            runningSerialNo = 2,
            patientName = "Sita",
            testsSummary = "HEAD AP",
            testCount = 1,
            departments = setOf(com.example.data.model.TestDepartment.XRAY),
            billedPaise = 400_00L,
            commissionPaise = 120_00L
        )
        val g1 = com.example.domain.DoctorCommissionDateGroup(
            dateIso = "2026-11-23",
            patientCount = 1,
            testCount = 1,
            totalBilledPaise = 400_00L,
            totalCommissionPaise = 120_00L,
            rows = listOf(row1)
        )
        val g2 = com.example.domain.DoctorCommissionDateGroup(
            dateIso = "2026-11-24",
            patientCount = 1,
            testCount = 1,
            totalBilledPaise = 400_00L,
            totalCommissionPaise = 120_00L,
            rows = listOf(row2)
        )
        val report = com.example.domain.DoctorCommissionReport(
            doctor = doc,
            fromDate = "2026-11-01",
            toDate = "2026-11-24",
            departmentFilter = com.example.data.model.DepartmentFilter.ALL,
            totalPatients = 2,
            totalTests = 2,
            totalBilledPaise = 800_00L,
            totalCommissionPaise = 240_00L,
            paidInRangePaise = 0L,
            rangePendingPaise = 240_00L,
            overallPendingPaise = 240_00L,
            departmentSplit = com.example.domain.DepartmentSplitSummary(
                usgTestCount = 0,
                usgBilledPaise = 0L,
                usgCommissionPaise = 0L,
                pathologyTestCount = 1,
                pathologyBilledPaise = 400_00L,
                pathologyCommissionPaise = 120_00L,
                xrayTestCount = 1,
                xrayBilledPaise = 400_00L,
                xrayCommissionPaise = 120_00L
            ),
            dateGroupsNewestFirst = listOf(g2, g1),
            dateGroupsChronological = listOf(g1, g2)
        )
        val csv = CsvBackupManager.exportDoctorCommissionCsv(report)
        assertFalse(csv.contains("Day Sr."))
        assertFalse(csv.contains("#1"))
        assertFalse(csv.contains("#2"))
        assertFalse(csv.contains("Date Subtotal"))
        assertFalse(csv.contains("SUBTOTAL"))
        val lines = csv.lines()
        val headerIdx = lines.indexOfFirst { it.startsWith("Sr. No.,Date,") }
        assertTrue(headerIdx >= 0)
        val headerCols = CsvBackupManager.parseCsvRecords(lines[headerIdx])[0]
        assertEquals(
            listOf("Sr. No.", "Date", "Patient Name", "Tests Performed", "Total Price", "Total Commission"),
            headerCols
        )
        val row1Cols = CsvBackupManager.parseCsvRecords(lines[headerIdx + 1])[0]
        assertEquals(6, row1Cols.size)
        assertEquals(listOf("1", "2026-11-23", "Ramesh", "CBC", "400", "120"), row1Cols)
        val row2Cols = CsvBackupManager.parseCsvRecords(lines[headerIdx + 2])[0]
        assertEquals(6, row2Cols.size)
        assertEquals(listOf("2", "2026-11-24", "Sita", "HEAD AP", "400", "120"), row2Cols)
        val grandCols = CsvBackupManager.parseCsvRecords(lines[headerIdx + 3])[0]
        assertEquals(6, grandCols.size)
        assertEquals(listOf("", "", "GRAND TOTAL", "2 patients, 2 tests", "800", "240"), grandCols)
        assertTrue(csv.contains("X-Ray Tests"))
    }

    @Test
    fun `money utils formats and parses paise and basis points accurately`() {
        assertEquals(1250_50L, MoneyUtils.parseRupeesToPaise("1250.50"))
        assertEquals(5000, MoneyUtils.parsePercentToBps("50"))
        assertEquals("50%", MoneyUtils.bpsToPercentString(5000))
    }

    @Test
    fun `parseAndValidate supports 19-col settings fixed rates and 11-col entry commissions source`() {
        val v5Csv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,pathologyPercentBps,xrayPercentBps,autoPayOnEntrySave,autoPayMethod,updatedAt,normalCommissionType,normalFixedPaise,level2CommissionType,level2FixedPaise,globalCommissionType,globalFixedPaise,pathologyCommissionType,pathologyFixedPaise,xrayCommissionType,xrayFixedPaise
            default,5000,3000,4000,3000,3000,true,CASH,1700000000000,FIXED,25000,PERCENT,0,FIXED,15000,FIXED,10000,PERCENT,0
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            d1,Dr. Gupta,9876543210,City Clinic,NONE,0,0,true,1700000000000,1700000000000
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,department,isActive,createdAt,updatedAt
            t1,USG Whole Abdomen,Abdomen,100000,NORMAL,USG,true,1700000000000,1700000000000
            ## SECTION:DOCTOR_TEST_RATES
            id,doctorId,testId,commissionType,commissionValue,updatedAt
            ## SECTION:ENTRIES
            id,entryDate,serialNo,patientName,patientAge,patientGender,patientMobile,doctorId,doctorNameSnapshot,totalOriginalPricePaise,discountPaise,finalCollectedPaise,totalCommissionPaise,manualOverrideType,manualOverrideValue,notes,createdAt,updatedAt
            e1,2026-12-01,1,Ramesh,30,MALE,,d1,Dr. Gupta,50000,0,50000,10000,NONE,0,,1700000000000,1700000000000
            ## SECTION:ENTRY_TESTS
            id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,departmentSnapshot,catalogPricePaise,entryPricePaise,updatedAt
            et1,e1,t1,USG Whole Abdomen,Abdomen,NORMAL,USG,100000,50000,1700000000000
            ## SECTION:ENTRY_COMMISSIONS
            id,entryId,entryTestId,doctorId,sourceRule,rateType,rateValue,basePricePaise,commissionPaise,updatedAt,commissionSource
            ec1,e1,et1,d1,MANUAL_LINE,FIXED,10000,50000,10000,1700000000000,MANUAL
            ## SECTION:PAYMENTS
            id,doctorId,paymentDate,amountPaise,method,reference,notes,isReversal,reversedPaymentId,entryId,source,createdAt,updatedAt
            ## SECTION:LOCKED_MONTHS
            id,monthKey,lockedAt,updatedAt
            ## SECTION:SERIAL_COUNTERS
            id,entryDate,highestSerial,updatedAt
        """.trimIndent()

        val (counts, payload) = CsvBackupManager.parseAndValidate(v5Csv)
        assertEquals(1, counts.entriesCount)
        val settings = payload.settings!!
        assertEquals(com.example.data.model.CommissionRateType.FIXED, settings.normalCommissionType)
        assertEquals(250_00L, settings.normalFixedPaise)
        assertEquals(com.example.data.model.CommissionRateType.PERCENT, settings.level2CommissionType)
        assertEquals(com.example.data.model.CommissionRateType.FIXED, settings.globalCommissionType)
        assertEquals(150_00L, settings.globalFixedPaise)
        assertEquals(com.example.data.model.CommissionRateType.FIXED, settings.pathologyCommissionType)
        assertEquals(100_00L, settings.pathologyFixedPaise)

        assertEquals(1, payload.entryCommissions.size)
        val ec = payload.entryCommissions[0]
        assertEquals(com.example.data.model.CommissionRuleSource.MANUAL_LINE, ec.sourceRule)
        assertEquals(com.example.data.model.CommissionSource.MANUAL, ec.commissionSource)
        assertEquals(100_00L, ec.commissionPaise)
    }

    @Test
    fun `parseAndValidate supports 20-col settings renumber flag and 14-col payments linkedPaymentId with REVERSAL_UNDO`() {
        val v6Csv = """
            ${CsvBackupManager.HEADER_VERSION}
            ## SECTION:SETTINGS
            id,normalPercentBps,level2PercentBps,globalPercentBps,pathologyPercentBps,xrayPercentBps,autoPayOnEntrySave,autoPayMethod,updatedAt,normalCommissionType,normalFixedPaise,level2CommissionType,level2FixedPaise,globalCommissionType,globalFixedPaise,pathologyCommissionType,pathologyFixedPaise,xrayCommissionType,xrayFixedPaise,renumberSerialsAfterDelete
            default,5000,3000,4000,3000,3000,true,CASH,1700000000000,PERCENT,0,PERCENT,0,PERCENT,0,PERCENT,0,PERCENT,0,false
            ## SECTION:DOCTORS
            id,name,phone,clinic,defaultCommissionType,defaultCommissionValue,openingBalancePaise,isActive,createdAt,updatedAt
            d1,Dr. Gupta,9876543210,City Clinic,NONE,0,0,true,1700000000000,1700000000000
            ## SECTION:TESTS
            id,name,category,defaultPricePaise,level,department,isActive,createdAt,updatedAt
            ## SECTION:DOCTOR_TEST_RATES
            id,doctorId,testId,commissionType,commissionValue,updatedAt
            ## SECTION:ENTRIES
            id,entryDate,serialNo,patientName,patientAge,patientGender,patientMobile,doctorId,doctorNameSnapshot,totalOriginalPricePaise,discountPaise,finalCollectedPaise,totalCommissionPaise,manualOverrideType,manualOverrideValue,notes,createdAt,updatedAt
            ## SECTION:ENTRY_TESTS
            id,entryId,testId,testNameSnapshot,categorySnapshot,levelSnapshot,departmentSnapshot,catalogPricePaise,entryPricePaise,updatedAt
            ## SECTION:ENTRY_COMMISSIONS
            id,entryId,entryTestId,doctorId,sourceRule,rateType,rateValue,basePricePaise,commissionPaise,updatedAt,commissionSource
            ## SECTION:PAYMENTS
            id,doctorId,paymentDate,amountPaise,method,reference,notes,isReversal,reversedPaymentId,entryId,source,createdAt,updatedAt,linkedPaymentId
            p1,d1,2026-12-01,50000,CASH,M1,,false,,,MANUAL,1700000000000,1700000000000,
            p2,d1,2026-12-02,-50000,CASH,REV-M1,,true,p1,,MANUAL,1700000000000,1700000000000,
            p3,d1,2026-12-03,50000,CASH,UNDO-REV-M1,,false,,,REVERSAL_UNDO,1700000000000,1700000000000,p2
            ## SECTION:LOCKED_MONTHS
            id,monthKey,lockedAt,updatedAt
            ## SECTION:SERIAL_COUNTERS
            id,entryDate,highestSerial,updatedAt
        """.trimIndent()

        val (counts, payload) = CsvBackupManager.parseAndValidate(v6Csv)
        assertEquals(3, counts.paymentsCount)
        assertEquals(false, payload.settings?.renumberSerialsAfterDelete)
        assertEquals(null, payload.payments[0].linkedPaymentId)
        assertEquals(com.example.data.model.PaymentSource.REVERSAL_UNDO, payload.payments[2].source)
        assertEquals("p2", payload.payments[2].linkedPaymentId)
    }
}
