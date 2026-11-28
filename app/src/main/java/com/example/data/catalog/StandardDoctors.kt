package com.example.data.catalog

import com.example.data.local.entity.DoctorEntity
import com.example.data.model.CommissionRateType
import java.util.Locale
import java.util.UUID

data class BulkDoctorLoadResult(
    val addedCount: Int,
    val skippedCount: Int,
    val insertedDoctors: List<DoctorEntity> = emptyList()
)

object StandardDoctors {

    val DEFAULT_COMMISSION_TYPE: CommissionRateType = CommissionRateType.PERCENT
    const val DEFAULT_COMMISSION_VALUE_BPS: Long = 5000L

    val doctors: List<Pair<String, String>> = listOf(
        "Ravindra Kumar" to "Jataur",
        "Manisha Singh" to "Mairwa",
        "Sunil Kumar" to "Don",
        "Aliyakat Khan" to "Thepha",
        "MD Mushtafa" to "Draila",
        "Dharmendra Kumar" to "English",
        "A.K Mishra" to "Kumhati",
        "Madan Yadav" to "Jataur",
        "B.K Sharma" to "Khirauri",
        "K.K Mishra" to "Bawna",
        "Kumari Priyanka" to "Darauli",
        "Anjani Mishra" to "Kumti",
        "B. Baidh Jee" to "Sariya",
        "S. Kumar" to "Bataur",
        "Saddam Seikh" to "",
        "Ankit Patel" to "Dhanauti",
        "S. prasad" to "Rahtaua",
        "Sanjay Chaubey" to "Jataur",
        "Pradumn Singh" to "Hata",
        "G.K Chauhan" to "English",
        "R.D Ansari" to "Gajhadwa",
        "Akhilesh Kushwaha" to "Parasiya",
        "R.P Singh" to "Hata",
        "Rahul Kumar" to "Hariram Chowk",
        "Ayushi Lab" to "Rampur",
        "Prince Yadav" to "Navada",
        "Saddam Ansari" to "Rampur Bujurg",
        "S.K Tiwari" to "Hariram Chowk",
        "Dharmdeo Singh" to "Ratasiya",
        "A.K Yadav" to "Tikampar",
        "Abhay Verma" to "Hariram Chowk",
        "Ashmuhammad" to "Sohanpur",
        "C.L Yadav" to "Rampur Bujurg",
        "Munna Kumar" to "Kurwasiya",
        "R.A Yadav" to "Pratappur",
        "Awadhesh Kumar" to "Rampur",
        "Mannu Kumar" to "Jagdish Bankata",
        "Anand Kumar" to "Siya Medical",
        "R.B Singh" to "Hata",
        "C. Yadav" to "Hariram Chowk",
        "P.N Singh" to "Padri Bazar",
        "R.M Lari" to "Bankata",
        "N.K Prasad" to "Bawna",
        "Sandeep Thakur" to "Vijaypur",
        "Brajesh Kumar" to "Mairwa",
        "Kamlesh Kumar" to "Tadwa",
        "Jitendra Kumar" to "",
        "Rajeshwar Rai" to "Narayanpur",
        "C.O. Ansari" to "Mairwa",
        "M.K Singh BHMS" to "Shardha Homeo",
        "P.K Sarkar" to "Bawna",
        "H.K Pandey" to "Kuhmti",
        "Sameer Ahmad" to "Guthni",
        "Sambhu Chaudhary" to "Guthni",
        "Sanjay Kumar" to "Jataur",
        "P.K Singh" to "Darauli",
        "Zahid Hussain" to "Jataur",
        "Vinay Kumar" to "Bawna",
        "OM Pharma" to "Selaur",
        "T.N Singh" to "Tadwa",
        "Raj Kumar" to "Baluwa",
        "J.D Singh" to "Hariram Chowk",
        "Sri Ram Medical" to "Rampur",
        "Premchand" to "Batrauli",
        "R.K Chauhan" to "Rampur Bujurg",
        "Manan Prasad" to "Mairwa Dham",
        "Ram Kumar" to "Mairwa",
        "Rishu Jee" to "Mairwa",
        "Vikash Ojha" to "Harnatar",
        "V. Prasad" to "Babhnauli",
        "M. Kumar" to "Akolhi",
        "Madhu Sinha" to "Mairwa",
        "Ajmat Hussain" to "Mairwa Dham",
        "P.K Rai MBBS" to "Mairwa Dham",
        "P.K Gupta" to "Mairwa",
        "Makhan Chauhan" to "Akolhi",
        "D.N Singh" to "Mairwa",
        "Ashok Medical" to "Mairwa",
        "H.M Zainuddin" to "Mairwa Dham",
        "Sunil Kumar Mishra" to "Mairwa",
        "Vivek Kumar Chaubey" to "Mairwa",
        "Chandan Kumar" to "Maniya",
        "S.K Rai" to "Jamuaa",
        "A.M Ansari" to "Nautan",
        "MD Wasiullah" to "Mairwa",
        "H. Kumar" to "Mairwa Dham",
        "Hakim Azaharuddin" to "Mairwa",
        "Ramesh Jee" to "Mairwa",
        "P.N Singh" to "Mairwa",
        "Tarbabu" to "Shivpur",
        "Mukesh Kumar" to "Mairwa",
        "V. Kesri MJ" to "Mairwa",
        "Sunita Mishra" to "Mairwa",
        "C.K Yadav" to "Mairwa",
        "Pradeep Kumar" to "Muiya",
        "Matri Pathi" to "Mairwa",
        "Kyash Ahmad" to "Mairwa",
        "S. Kumar BAMS" to "Srinagar",
        "M.B Khan" to "Thepha",
        "O.P Yadav MBBS" to "Mairwa",
        "Vivek Kumar Singh" to "Purani Sabzi Mandi",
        "Nagendra Singh" to "Mairwa Dham",
        "M.K Singh BHMS" to "Pranagadhi",
        "Rakesh Singh" to "Akolhi",
        "Bihar jach Ghar" to "Mairwa",
        "S. Kumar BAMS" to "Padri Bazar",
        "Shyam Kumar" to "Mairwa",
        "Mushtaq Ansari" to "Mairwa",
        "Amrendra Yadav" to "Muiya",
        "Archna Diwedi" to "Mairwa",
        "Amrit Kumar MD" to "Mairwa",
        "Om Kishore Jee" to "Mairwa",
        "S. Aryan" to "Domdih",
        "P.K Sarkar" to "Batrauli",
        "A.K Singh" to "Khushboo clinic",
        "Dr Ramkumar Singh" to "Jagdish BKT",
        "N. Nandini" to "Mairwa",
        "P.K Ranjan" to "Bankata",
        "V.N Tiwari" to "Shahpur",
        "H.K Pal" to "Pratappur",
        "A.K Mishra" to "Rampur Bujurg",
        "A. Zafar" to "Hata",
        "Rahul Singh MD" to "Bankata",
        "U.K Yadav" to "Vijaypur",
        "C.Q. Saheb" to "Mairwa",
        "J.X Kushwaha BEMS" to "Mairwa",
        "Nawal Kishore" to "Jataur",
        "B.K Singh BAMS" to "Srinagar"
    )

    fun doctorKey(name: String, address: String): String {
        return "${name.trim().lowercase(Locale.ROOT)}|${address.trim().lowercase(Locale.ROOT)}"
    }

    fun deterministicId(name: String, address: String): String {
        val raw = "doctor|${name.trim().lowercase(Locale.ROOT)}|${address.trim().lowercase(Locale.ROOT)}"
        return UUID.nameUUIDFromBytes(raw.toByteArray(Charsets.UTF_8)).toString()
    }

    fun prepareMergeInsert(
        existingDoctors: List<DoctorEntity>,
        now: Long = System.currentTimeMillis()
    ): BulkDoctorLoadResult {
        val seenIds = existingDoctors.mapTo(HashSet()) { it.id }
        val seenKeys = existingDoctors
            .mapTo(HashSet()) { doctorKey(it.name, it.clinic) }

        val toInsert = mutableListOf<DoctorEntity>()
        var skipped = 0

        doctors.forEach { (rawName, rawAddress) ->
            val trimmedName = rawName.trim()
            val trimmedAddress = rawAddress.trim()
            val key = doctorKey(trimmedName, trimmedAddress)
            val detId = deterministicId(trimmedName, trimmedAddress)
            if (!seenIds.contains(detId) && !seenKeys.contains(key)) {
                seenIds.add(detId)
                seenKeys.add(key)
                toInsert.add(
                    DoctorEntity(
                        id = detId,
                        name = trimmedName,
                        phone = "",
                        clinic = trimmedAddress,
                        defaultCommissionType = DEFAULT_COMMISSION_TYPE,
                        defaultCommissionValue = DEFAULT_COMMISSION_VALUE_BPS,
                        openingBalancePaise = 0L,
                        isActive = true,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                skipped++
            }
        }

        return BulkDoctorLoadResult(
            addedCount = toInsert.size,
            skippedCount = skipped,
            insertedDoctors = toInsert
        )
    }
}
