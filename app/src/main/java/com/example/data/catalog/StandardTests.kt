package com.example.data.catalog

import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.TestDepartment
import com.example.data.model.TestLevel
import java.util.Locale
import java.util.UUID

data class StandardTestSpec(
    val name: String,
    val department: TestDepartment,
    val category: String,
    val priceRupees: Long,
    val level: TestLevel = TestLevel.NORMAL
) {
    val pricePaise: Long
        get() = priceRupees * 100L
}

object StandardTests {

    val pathologyTests: List<StandardTestSpec> = listOf(
        StandardTestSpec("CBC", TestDepartment.PATHOLOGY, "Pathology", 400),
        StandardTestSpec("HIV", TestDepartment.PATHOLOGY, "Pathology", 400),
        StandardTestSpec("HBSAG", TestDepartment.PATHOLOGY, "Pathology", 300),
        StandardTestSpec("HCV", TestDepartment.PATHOLOGY, "Pathology", 300),
        StandardTestSpec("VDRL", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("HB %", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("BSR", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("URINE R/E", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("L.F.T.", TestDepartment.PATHOLOGY, "Pathology", 800),
        StandardTestSpec("K.F.T.", TestDepartment.PATHOLOGY, "Pathology", 800),
        StandardTestSpec("LIPID PROFILE", TestDepartment.PATHOLOGY, "Pathology", 800),
        StandardTestSpec("ELECTROLYTE", TestDepartment.PATHOLOGY, "Pathology", 800),
        StandardTestSpec("WIDAL", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("M.P", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("ELYSA FOR M.P.", TestDepartment.PATHOLOGY, "Pathology", 400),
        StandardTestSpec("DENGUE", TestDepartment.PATHOLOGY, "Pathology", 1200),
        StandardTestSpec("URIC ACID", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("ASOTITLE", TestDepartment.PATHOLOGY, "Pathology", 500),
        StandardTestSpec("R FACTOR", TestDepartment.PATHOLOGY, "Pathology", 400),
        StandardTestSpec("ESR", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("C.R.P", TestDepartment.PATHOLOGY, "Pathology", 500),
        StandardTestSpec("CREATNINE", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("BILIRUBIN", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("SEMEN", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("ABO (BLOOD GROUP)", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("SGPT", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("SGOT", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("CALCIUM", TestDepartment.PATHOLOGY, "Pathology", 400),
        StandardTestSpec("T3 T4 TSH (THYROID)", TestDepartment.PATHOLOGY, "Pathology", 700),
        StandardTestSpec("HBA1C", TestDepartment.PATHOLOGY, "Pathology", 800),
        StandardTestSpec("T.B. GOLD", TestDepartment.PATHOLOGY, "Pathology", 3000),
        StandardTestSpec("TORCH 10", TestDepartment.PATHOLOGY, "Pathology", 3500),
        StandardTestSpec("TC-DC", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("BT-CT", TestDepartment.PATHOLOGY, "Pathology", 100),
        StandardTestSpec("M.T.", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("URINE CULTURE", TestDepartment.PATHOLOGY, "Pathology", 400),
        StandardTestSpec("FALARIA", TestDepartment.PATHOLOGY, "Pathology", 800),
        StandardTestSpec("P.P & FASTING (SUGAR)", TestDepartment.PATHOLOGY, "Pathology", 200),
        StandardTestSpec("NTCCP", TestDepartment.PATHOLOGY, "Pathology", 1200)
    )

    val xrayTests: List<StandardTestSpec> = listOf(
        StandardTestSpec("HEAD AP", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("HEAD LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("PNS", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("EAR (MOUSTYD)", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("EAR BOTH AP/LAT", TestDepartment.XRAY, "X-Ray", 1200),
        StandardTestSpec("CRVICAL SPINE AP/LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("SHOLDER", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("SHOLDER AP/LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("CLAVICAL AP", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("CHEST AP/PA", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("THORACIC SPINE AP/LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("LUMBER SPINE AP/LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("KUB", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("ABDOMEN ERECT AP", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("ABDOMEN SUPINE AP", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("PELVIS AP", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("HIP JNT AP", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("HIP JNT AP/LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("THIGH AP/LAT", TestDepartment.XRAY, "X-Ray", 600),
        StandardTestSpec("KNEE JNT AP/LAT", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("LEG AP/LAT", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("ANKLE JNT AP/LAT", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("FOOT AP/OBL", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("FORARM AP/LAT", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("ELBOW JNT AP/LAT", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("WRIST JNT AP/LAT/OBL", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("HAND AP/LAT", TestDepartment.XRAY, "X-Ray", 400),
        StandardTestSpec("FINGER AP/OBL", TestDepartment.XRAY, "X-Ray", 400)
    )

    val usgTests: List<StandardTestSpec> = listOf(
        StandardTestSpec("USG - W/A", TestDepartment.USG, "Ultrasound", 800),
        StandardTestSpec("USG - L/A", TestDepartment.USG, "Ultrasound", 600),
        StandardTestSpec("USG - F/W/B", TestDepartment.USG, "Ultrasound", 600),
        StandardTestSpec("USG - LEVEL 2", TestDepartment.USG, "Ultrasound", 2200, level = TestLevel.LEVEL_2),
        StandardTestSpec("USG - KUB", TestDepartment.USG, "Ultrasound", 600),
        StandardTestSpec("USG - CHEST", TestDepartment.USG, "Ultrasound", 1200),
        StandardTestSpec("USG - SCROTUM", TestDepartment.USG, "Ultrasound", 1200),
        StandardTestSpec("USG - B/L BREST", TestDepartment.USG, "Ultrasound", 1200),
        StandardTestSpec("USG - NECK", TestDepartment.USG, "Ultrasound", 1200),
        StandardTestSpec("USG - FOLLICULAR STUDY", TestDepartment.USG, "Ultrasound", 1600),
        StandardTestSpec("USG - GUIDED ASPIRATION", TestDepartment.USG, "Ultrasound", 2000)
    )

    val allSpecs: List<StandardTestSpec> = pathologyTests + xrayTests + usgTests

    fun testKey(department: TestDepartment, name: String): String {
        return "${department.name}|${name.trim().lowercase(Locale.ROOT)}"
    }

    fun deterministicId(department: TestDepartment, name: String): String {
        val raw = "test|${department.name}|${name.trim().lowercase(Locale.ROOT)}"
        return UUID.nameUUIDFromBytes(raw.toByteArray(Charsets.UTF_8)).toString()
    }

    fun buildCatalogEntities(now: Long = System.currentTimeMillis()): List<TestCatalogEntity> {
        return allSpecs.map { spec ->
            TestCatalogEntity(
                id = deterministicId(spec.department, spec.name),
                name = spec.name,
                category = spec.category,
                defaultPricePaise = spec.pricePaise,
                level = spec.level,
                department = spec.department,
                isActive = true,
                createdAt = now,
                updatedAt = now
            )
        }
    }
}
