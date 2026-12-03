package com.example.domain

import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.TestCatalogEntity
import com.example.data.model.TestDepartment
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class RegisterPageType {
    USG,
    PATHOLOGY
}

sealed class DoctorMatchResult {
    data class Matched(val doctor: DoctorEntity) : DoctorMatchResult()
    data class ChooseDoctor(
        val candidates: List<DoctorEntity>,
        val rawName: String
    ) : DoctorMatchResult()
    data object Self : DoctorMatchResult()
    data class NotMatched(val rawName: String) : DoctorMatchResult()
}

sealed class TestMatchResult {
    data class Matched(val test: TestCatalogEntity) : TestMatchResult()
    data class ChooseTest(
        val candidates: List<TestCatalogEntity>,
        val rawName: String
    ) : TestMatchResult()
    data class NotMatched(val rawName: String) : TestMatchResult()
}

object RegisterMatcher {

    private val pathologyAliases: Map<String, List<String>> = mapOf(
        "LFT" to listOf("LFT", "LIVERFUNCTIONTEST", "LIVERFUNCTION", "LFTS", "BILIRUBINPROFILE"),
        "KFT" to listOf("KFT", "RFT", "KIDNEYFUNCTIONTEST", "RENALFUNCTIONTEST", "RENALPROFILE"),
        "HB" to listOf("HB", "HBPCT", "HBPERCENT", "HEMOGLOBIN", "HAEMOGLOBIN", "HGB", "HBGM"),
        "CBC" to listOf("CBC", "COMPLETEBLOODCOUNT", "COMPLETBLOODCOUNT", "HEMOGRAM", "CBP", "HBTLCDLC"),
        "PPFASTINGSUGAR" to listOf("SUGAR", "BLOODSUGAR", "FBS", "PPBS", "FBSPPBS", "PP", "FASTING", "PPFASTING", "FASTINGSUGAR", "PPSUGAR", "SUGARPP", "SUGARFASTING", "FPP", "PPF", "GLUCOSPP", "GLUCOSE"),
        "BSR" to listOf("BSR", "RBS", "RANDOMSUGAR", "RANDOMBLOODSUGAR"),
        "CREATNINE" to listOf("CREATININE", "CREATNINE", "CREAT", "SCREAT", "SERUMCREATININE", "CR", "SCR", "CREATININ"),
        "URINERE" to listOf("URINE", "URINERE", "URINERM", "URINEROUTINE", "URINEEXAMINATION", "URINEEXAM"),
        "URINECULTURE" to listOf("URINECULTURE", "URINECS", "UCULTURE"),
        "ABOBLOODGROUP" to listOf("ABO", "BG", "BLOODGROUP", "BLOODGR", "ABORH", "GROUPING"),
        "T3T4TSHTHYROID" to listOf("THYROID", "TFT", "T3T4TSH", "THYROIDPROFILE", "THYROIDFUNCTION"),
        "MP" to listOf("MP", "MALARIA", "MALARIAPARASITE"),
        "ELYSAFORMP" to listOf("ELISAMP", "ELYSAMP", "ELISAFORMP", "ELYSAFORMP"),
        "CRP" to listOf("CRP", "CRPREACTIVE", "CREACTIVEPROTEIN"),
        "LIPIDPROFILE" to listOf("LIPID", "LIPIDPROFILE", "LIPIDS", "CHOLESTEROL"),
        "ELECTROLYTE" to listOf("ELECTROLYTE", "ELECTROLYTES", "SERUMELECTROLYTE", "NAKP"),
        "ASOTITLE" to listOf("ASO", "ASOTITRE", "ASOTITER", "ASOTITLE"),
        "RFACTOR" to listOf("RFACTOR", "RAFACTOR", "RA", "RHEUMATOIDFACTOR"),
        "MT" to listOf("MT", "MANTOUX", "MANTOUXTEST"),
        "TBGOLD" to listOf("TBGOLD", "QUANTIFERON", "IGRA"),
        "HBSAG" to listOf("HBSAG", "AUSTRALIAANTIGEN"),
        "HIV" to listOf("HIV", "HIV12"),
        "HCV" to listOf("HCV", "ANTIHCV"),
        "VDRL" to listOf("VDRL", "RPR"),
        "WIDAL" to listOf("WIDAL", "TYPHOID", "VIDAL"),
        "DENGUE" to listOf("DENGUE", "NS1", "DENGUEIGMIGG", "DENGUENS1"),
        "URICACID" to listOf("URICACID", "SURICACID", "URIC"),
        "BILIRUBIN" to listOf("BILIRUBIN", "SBILIRUBIN", "TBIL"),
        "SGPT" to listOf("SGPT", "ALT"),
        "SGOT" to listOf("SGOT", "AST"),
        "CALCIUM" to listOf("CALCIUM", "CA", "SCALCIUM"),
        "HBA1C" to listOf("HBA1C", "A1C", "GLYCOSYLATEDHB"),
        "TCDC" to listOf("TCDC", "TLC", "TLCDLC"),
        "BTCT" to listOf("BTCT", "BLEEDINGCLOTTING"),
        "SEMEN" to listOf("SEMEN", "SEMENANALYSIS"),
        "FALARIA" to listOf("FALARIA", "FILARIA", "MF"),
        "ESR" to listOf("ESR"),
        "CHESTAPPA" to listOf("CHESTPA", "CHESTAP", "CHESTAPPA", "CXR", "CXRPA", "XRAYCHEST"),
        "LUMBERSPINEAPLAT" to listOf("LSSPINE", "LUMBARSPINE", "LUMBERSPINE", "LSSPINEAPLAT"),
        "CRVICALSPINEAPLAT" to listOf("CSPINE", "CERVICALSPINE", "CSPINEAPLAT"),
        "KUB" to listOf("KUB", "XRAYKUB")
    )

    private val usgAliases: Map<String, List<String>> = mapOf(
        "USGWA" to listOf("WA", "USGWA", "WHOLEABD", "WHOLEABDOMEN", "ABDOMEN", "FULLABDOMEN", "USGWHOLEABD", "USGWHOLEABDOMEN", "ABD", "WAP", "WHOLEABDOMENPELVIS"),
        "USGLA" to listOf("LA", "USGLA", "LOWERABD", "LOWERABDOMEN", "PELVIS", "USGPELVIS", "LABD"),
        "USGFWB" to listOf("FWB", "USGFWB", "OBS", "OBSTETRIC", "OBSTETRICS", "ANC", "PREGNANCY", "FOETALWELLBEING", "FETALWELLBEING", "USGOBS", "USGANC"),
        "USGLEVEL2" to listOf("LEVEL2", "USGLEVEL2", "LVL2", "LEVELII", "TIFFA", "ANOMALY", "ANOMALYSCAN", "USGANOMALY"),
        "USGKUB" to listOf("KUB", "USGKUB", "KUBP", "USGKUBP"),
        "USGCHEST" to listOf("CHEST", "USGCHEST", "THORAX", "USGTHORAX"),
        "USGSCROTUM" to listOf("SCROTUM", "USGSCROTUM", "TESTIS", "SCROTAL"),
        "USGBLBREST" to listOf("BREAST", "BLBREAST", "BLBREST", "USGBREAST", "USGBLBREST", "USGBLBREAST"),
        "USGNECK" to listOf("NECK", "USGNECK", "THYROID", "USGTHYROID"),
        "USGFOLLICULARSTUDY" to listOf("FOLLICULAR", "FOLLICULARSTUDY", "FOLLICULARMONITORING", "USGFOLLICULAR", "FOLLICULOMETRY"),
        "USGGUIDEDASPIRATION" to listOf("ASPIRATION", "GUIDEDASPIRATION", "USGGUIDEDASPIRATION", "FNAC")
    )

    private val aliasLookupByDept: Map<RegisterPageType, Map<String, String>> = mapOf(
        RegisterPageType.PATHOLOGY to buildAliasLookup(pathologyAliases),
        RegisterPageType.USG to buildAliasLookup(usgAliases)
    )

    private fun buildAliasLookup(canonicalMap: Map<String, List<String>>): Map<String, String> {
        val lookup = LinkedHashMap<String, String>()
        canonicalMap.forEach { (canonical, synonyms) ->
            synonyms.forEach { syn ->
                lookup[normalizeToken(syn)] = canonical
            }
        }
        return lookup
    }

    fun normalizeToken(raw: String): String {
        return raw.trim()
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9\\u0900-\\u097F]"), "")
    }

    fun normalizeUsgCore(raw: String): String {
        val token = normalizeToken(raw)
        return token.removePrefix("USG").ifBlank { token }
    }

    fun stripDoctorPrefix(raw: String): String {
        return raw.trim()
            .replace(Regex("^(डॉ\\.?|DR\\.?)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^डॉक्टर\\s+"), "")
            .trim()
    }

    fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            for (j in 0..b.length) prev[j] = curr[j]
        }
        return prev[b.length]
    }

    fun similarityRatio(rawA: String, rawB: String): Double {
        val a = normalizeToken(rawA)
        val b = normalizeToken(rawB)
        return normalizedSimilarity(a, b)
    }

    fun normalizedSimilarity(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        val dist = levenshteinDistance(a, b)
        val maxLen = max(a.length, b.length)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    fun matchTest(
        rawTestName: String,
        pageType: RegisterPageType,
        catalogTests: List<TestCatalogEntity>,
        testAliases: Map<String, String> = emptyMap(),
        isOfflineMode: Boolean = false
    ): TestMatchResult {
        val trimmed = rawTestName.trim()
        val queryToken = normalizeToken(trimmed)
        if (queryToken.isEmpty()) return TestMatchResult.NotMatched(rawTestName)

        val eligibleTests = catalogTests.filter { test ->
            when (pageType) {
                RegisterPageType.USG -> test.department == TestDepartment.USG
                RegisterPageType.PATHOLOGY -> test.department == TestDepartment.PATHOLOGY || test.department == TestDepartment.XRAY
            }
        }
        if (eligibleTests.isEmpty() && testAliases.isEmpty()) return TestMatchResult.NotMatched(rawTestName)

        // 0. Learned alias override from user corrections (always checked first)
        val learnedTestId = testAliases[queryToken]
            ?: if (pageType == RegisterPageType.USG) testAliases[normalizeUsgCore(trimmed)] else null
        if (learnedTestId != null) {
            (eligibleTests.firstOrNull { it.id == learnedTestId }
                ?: catalogTests.firstOrNull { it.id == learnedTestId })?.let {
                return TestMatchResult.Matched(it)
            }
        }
        if (eligibleTests.isEmpty()) return TestMatchResult.NotMatched(rawTestName)

        // 1. Exact normalized match
        eligibleTests.firstOrNull { normalizeToken(it.name) == queryToken }?.let {
            return TestMatchResult.Matched(it)
        }
        if (pageType == RegisterPageType.USG) {
            val coreQuery = normalizeUsgCore(trimmed)
            eligibleTests.firstOrNull { normalizeUsgCore(it.name) == coreQuery }?.let {
                return TestMatchResult.Matched(it)
            }
        }

        // 2. Alias lookup
        val aliasMap = aliasLookupByDept[pageType].orEmpty()
        val canonicalFromQuery = aliasMap[queryToken]
            ?: if (pageType == RegisterPageType.USG) aliasMap[normalizeUsgCore(trimmed)] else null
        if (canonicalFromQuery != null) {
            eligibleTests.firstOrNull { test ->
                val testNorm = normalizeToken(test.name)
                val testCanonical = aliasMap[testNorm]
                    ?: if (pageType == RegisterPageType.USG) aliasMap[normalizeUsgCore(test.name)] else null
                testNorm == canonicalFromQuery || testCanonical == canonicalFromQuery
            }?.let { return TestMatchResult.Matched(it) }
        }

        // 3. Fuzzy similarity
        data class ScoredTest(val test: TestCatalogEntity, val score: Double)

        val scored = if (queryToken.length >= if (isOfflineMode) 2 else 4) {
            eligibleTests.map { test ->
                val candToken = normalizeToken(test.name)
                val directScore = normalizedSimilarity(queryToken, candToken)
                val usgCoreScore = if (pageType == RegisterPageType.USG) {
                    normalizedSimilarity(normalizeUsgCore(trimmed), normalizeUsgCore(test.name))
                } else {
                    0.0
                }
                val aliasSimScore = if (queryToken.length >= 3) {
                    aliasMap.entries.maxOfOrNull { (synKey, canonical) ->
                        val synSim = normalizedSimilarity(queryToken, synKey)
                        val synThreshold = if (isOfflineMode) 0.65 else 0.80
                        if (synSim >= synThreshold && (candToken == canonical || (pageType == RegisterPageType.USG && normalizeUsgCore(test.name) == canonical))) {
                            synSim
                        } else {
                            0.0
                        }
                    } ?: 0.0
                } else {
                    0.0
                }
                val score = max(directScore, max(usgCoreScore, aliasSimScore))
                ScoredTest(test, score)
            }.sortedByDescending { it.score }
        } else {
            emptyList()
        }

        if (scored.isEmpty()) return TestMatchResult.NotMatched(rawTestName)

        if (!isOfflineMode) {
            val best = scored.first()
            return if (best.score >= 0.75) {
                TestMatchResult.Matched(best.test)
            } else {
                TestMatchResult.NotMatched(rawTestName)
            }
        }

        // Offline mode: auto-accept high confidence OR lowered threshold (>=0.60) ONLY when clearly ahead of 2nd candidate
        val top = scored[0]
        val secondScore = scored.getOrNull(1)?.score ?: 0.0
        val clearLead = (scored.size == 1) || (top.score - secondScore >= 0.14)
        if (top.score >= 0.78 && (scored.size == 1 || secondScore < 0.75 || top.score - secondScore >= 0.08)) {
            return TestMatchResult.Matched(top.test)
        }
        if (queryToken.length >= 3 && top.score >= 0.60 && clearLead) {
            return TestMatchResult.Matched(top.test)
        }

        val top3 = scored
            .filter { it.score >= 0.45 }
            .distinctBy { it.test.id }
            .take(3)
            .map { it.test }
        return if (top3.isNotEmpty()) {
            TestMatchResult.ChooseTest(candidates = top3, rawName = rawTestName)
        } else {
            TestMatchResult.NotMatched(rawTestName)
        }
    }

    fun matchDoctor(
        rawDoctorName: String,
        doctors: List<DoctorEntity>,
        doctorAliases: Map<String, String> = emptyMap(),
        isOfflineMode: Boolean = false
    ): DoctorMatchResult {
        val rawNorm = normalizeToken(rawDoctorName)
        val stripped = stripDoctorPrefix(rawDoctorName)
        val normQuery = normalizeToken(stripped)
        if (normQuery.isEmpty() && rawNorm.isEmpty()) {
            return DoctorMatchResult.NotMatched(rawDoctorName)
        }
        if (isExplicitSelf(normQuery)) {
            return DoctorMatchResult.Self
        }

        // 0. Learned alias override from user corrections (always checked first)
        val learnedDocId = doctorAliases[rawNorm] ?: doctorAliases[normQuery]
        if (learnedDocId != null) {
            if (learnedDocId == "__SELF__") {
                return DoctorMatchResult.Self
            }
            doctors.firstOrNull { it.id == learnedDocId }?.let {
                return DoctorMatchResult.Matched(it)
            }
        }
        if (doctors.isEmpty()) {
            return DoctorMatchResult.NotMatched(rawDoctorName)
        }

        data class ScoredDoc(
            val doctor: DoctorEntity,
            val nameScore: Double,
            val clinicBonus: Boolean,
            val combinedScore: Double
        )

        val candidateFloor = if (isOfflineMode) 0.45 else 0.78
        val scored = doctors.mapNotNull { doc ->
            val docNameClean = stripDoctorPrefix(doc.name)
            val normDocName = normalizeToken(docNameClean)
            if (normDocName.isEmpty()) return@mapNotNull null

            val normClinic = normalizeToken(doc.clinic)
            val nameSim = normalizedSimilarity(normQuery, normDocName)
            val fullWithClinicSim = if (normClinic.isNotEmpty()) {
                normalizedSimilarity(normQuery, normDocName + normClinic)
            } else {
                0.0
            }
            val prefixContainsClinic = normClinic.length >= 3 &&
                normQuery.contains(normClinic) &&
                normQuery.contains(normDocName.take(min(5, normDocName.length)))

            val bestBaseScore = max(nameSim, fullWithClinicSim)
            val finalNameScore = if (prefixContainsClinic) max(bestBaseScore, 0.92) else bestBaseScore

            if (finalNameScore >= candidateFloor) {
                val clinicInQuery = normClinic.length >= 3 && normQuery.contains(normClinic)
                ScoredDoc(
                    doctor = doc,
                    nameScore = finalNameScore,
                    clinicBonus = clinicInQuery,
                    combinedScore = finalNameScore + if (clinicInQuery) 0.15 else 0.0
                )
            } else {
                null
            }
        }.sortedByDescending { it.combinedScore }

        if (scored.isEmpty()) {
            return DoctorMatchResult.NotMatched(rawDoctorName)
        }

        if (!isOfflineMode) {
            // Online mode: preserve existing exact rules
            val clinicMatched = scored.filter { it.clinicBonus }
            if (clinicMatched.size == 1) {
                return DoctorMatchResult.Matched(clinicMatched.first().doctor)
            }

            val topScore = scored.first().nameScore
            val nearTop = scored
                .filter { (topScore - it.nameScore) <= 0.05 && it.nameScore >= 0.78 }
                .map { it.doctor }

            return if (nearTop.size == 1) {
                DoctorMatchResult.Matched(nearTop.first())
            } else {
                DoctorMatchResult.ChooseDoctor(
                    candidates = nearTop.distinctBy { it.id },
                    rawName = rawDoctorName
                )
            }
        }

        // Offline mode: auto-accept clinic disambiguated if nameScore >= 0.60, OR top >= 0.78 without near tie,
        // OR lowered threshold >= 0.60 ONLY when top candidate is clearly ahead of 2nd candidate
        val strongScored = scored.filter { it.nameScore >= 0.60 }
        val clinicMatched = strongScored.filter { it.clinicBonus }
        if (clinicMatched.size == 1) {
            return DoctorMatchResult.Matched(clinicMatched.first().doctor)
        }

        val top = scored[0]
        val secondNameScore = scored.getOrNull(1)?.nameScore ?: 0.0
        val nearTopAtHighThreshold = scored
            .filter { (top.nameScore - it.nameScore) <= 0.05 && it.nameScore >= 0.78 }
            .map { it.doctor }
            .distinctBy { it.id }

        if (top.nameScore >= 0.78 && nearTopAtHighThreshold.size == 1) {
            return DoctorMatchResult.Matched(nearTopAtHighThreshold.first())
        }

        val clearLead = (scored.size == 1) || (top.nameScore - secondNameScore >= 0.14)
        if (normQuery.length >= 3 && top.nameScore >= 0.60 && clearLead) {
            return DoctorMatchResult.Matched(top.doctor)
        }

        val top3 = scored
            .map { it.doctor }
            .distinctBy { it.id }
            .take(3)
        return DoctorMatchResult.ChooseDoctor(
            candidates = top3,
            rawName = rawDoctorName
        )
    }

    private fun isExplicitSelf(normToken: String): Boolean {
        return normToken == "SELF" ||
            normToken == "SELFNODOCTOR" ||
            normToken == "NODOCTOR" ||
            normToken == "DIRECT" ||
            normToken == "स्वयं" ||
            normToken == "स्वंय"
    }
}
