package com.example.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.data.local.entity.DoctorEntity
import com.example.data.local.entity.PatientEntryWithDetails
import com.example.data.model.DepartmentFilter
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionDateGroup
import com.example.domain.DoctorCommissionReport
import com.example.domain.MoneyUtils
import java.io.File
import java.io.FileOutputStream

object DoctorStatementPdfGenerator {
    const val PAGE_WIDTH = 595
    const val PAGE_HEIGHT = 842
    const val MARGIN = 32f
    const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN // 531f
    const val FOOTER_Y = PAGE_HEIGHT - 24f
    const val MAX_BODY_Y = PAGE_HEIGHT - 44f
    const val PAGE_1_START_Y = 212f
    const val NEXT_PAGE_START_Y = 128f
    const val TABLE_HEADER_HEIGHT = 24f

    data class StatementSummary(
        val doctor: DoctorEntity,
        val periodLabel: String,
        val entries: List<PatientEntryWithDetails>,
        val totalTests: Int,
        val totalBilledPaise: Long,
        val totalCommissionPaise: Long,
        val totalPaidPaise: Long,
        val pendingPaise: Long,
        val subtitleExtra: String = "",
        val dateGroups: List<DoctorCommissionDateGroup>? = null
    )

    data class TableRowData(
        val srNoCol: String,
        val dateCol: String,
        val daySrCol: String,
        val patientCol: String,
        val testsCol: String,
        val priceCol: String,
        val commissionCol: String
    )

    sealed class PdfSectionItem {
        data class DateHeader(
            val dateIso: String,
            val patientCount: Int
        ) : PdfSectionItem()

        data class PatientRow(
            val row: TableRowData,
            val zebra: Boolean
        ) : PdfSectionItem()

        data class DateSubtotal(
            val dateIso: String,
            val patientCount: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long
        ) : PdfSectionItem()

        data class GrandTotal(
            val totalPatients: Int,
            val totalTests: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long
        ) : PdfSectionItem()
    }

    data class PaginatedPage<T>(
        val pageNumber: Int,
        val totalPages: Int,
        val rows: List<T>
    ) {
        fun pageFooterLabel(): String = "Page $pageNumber of $totalPages"
    }

    private sealed class MeasuredItem {
        abstract val height: Float

        data class DateHeader(
            val title: String,
            override val height: Float = 22f
        ) : MeasuredItem()

        data class PatientRow(
            val data: TableRowData,
            val layouts: List<StaticLayout>,
            val zebra: Boolean,
            override val height: Float
        ) : MeasuredItem()

        data class DateSubtotal(
            val label: String,
            val billedText: String,
            val commissionText: String,
            override val height: Float = 24f
        ) : MeasuredItem()

        data class GrandTotal(
            val label: String,
            val billedText: String,
            val commissionText: String,
            override val height: Float = 26f
        ) : MeasuredItem()
    }

    // Column widths sum to 531f: 34 + 62 + 40 + 102 + 153 + 70 + 70 = 531
    private val colWidths = floatArrayOf(34f, 62f, 40f, 102f, 153f, 70f, 70f)
    private val colTitles = listOf(
        "Sr. No.",
        "Date",
        "Day Sr.",
        "Patient Name",
        "Tests Performed",
        "Total Price",
        "Total Commission"
    )

    fun buildPatientRows(entries: List<PatientEntryWithDetails>): List<TableRowData> {
        return entries
            .sortedWith(compareBy<PatientEntryWithDetails> { it.entry.entryDate }.thenBy { it.entry.serialNo })
            .mapIndexed { idx, item ->
                val testsText = item.tests.joinToString(", ") { it.testNameSnapshot }.ifBlank { "-" }
                TableRowData(
                    srNoCol = "${idx + 1}",
                    dateCol = item.entry.entryDate,
                    daySrCol = "#${item.entry.serialNo}",
                    patientCol = item.entry.patientName,
                    testsCol = testsText,
                    priceCol = MoneyUtils.formatPaise(item.entry.totalOriginalPricePaise),
                    commissionCol = MoneyUtils.formatPaise(item.entry.totalCommissionPaise)
                )
            }
    }

    fun buildSectionedItems(dateGroups: List<DoctorCommissionDateGroup>): List<PdfSectionItem> {
        val out = mutableListOf<PdfSectionItem>()
        var runningCounter = 0
        var grandPatients = 0
        var grandTests = 0
        var grandBilled = 0L
        var grandCommission = 0L

        dateGroups.sortedBy { it.dateIso }.forEach { group ->
            out.add(PdfSectionItem.DateHeader(dateIso = group.dateIso, patientCount = group.patientCount))
            group.rows
                .sortedWith(compareBy<com.example.domain.DoctorCommissionPatientRow> {
                    if (it.runningSerialNo > 0) it.runningSerialNo else it.serialNo
                })
                .forEachIndexed { idx, row ->
                    runningCounter++
                    val effectiveSr = if (row.runningSerialNo > 0) row.runningSerialNo else runningCounter
                    out.add(
                        PdfSectionItem.PatientRow(
                            row = TableRowData(
                                srNoCol = effectiveSr.toString(),
                                dateCol = row.entryDate,
                                daySrCol = "#${row.serialNo}",
                                patientCol = row.patientName,
                                testsCol = row.testsSummary,
                                priceCol = MoneyUtils.formatPaise(row.billedPaise),
                                commissionCol = MoneyUtils.formatPaise(row.commissionPaise)
                            ),
                            zebra = idx % 2 == 1
                        )
                    )
                }
            out.add(
                PdfSectionItem.DateSubtotal(
                    dateIso = group.dateIso,
                    patientCount = group.patientCount,
                    totalBilledPaise = group.totalBilledPaise,
                    totalCommissionPaise = group.totalCommissionPaise
                )
            )
            grandPatients += group.patientCount
            grandTests += group.testCount
            grandBilled += group.totalBilledPaise
            grandCommission += group.totalCommissionPaise
        }

        if (grandPatients > 0) {
            out.add(
                PdfSectionItem.GrandTotal(
                    totalPatients = grandPatients,
                    totalTests = grandTests,
                    totalBilledPaise = grandBilled,
                    totalCommissionPaise = grandCommission
                )
            )
        }
        return out
    }

    fun <T> paginateByHeight(
        items: List<T>,
        heightOf: (T) -> Float,
        page1StartY: Float = PAGE_1_START_Y,
        nextPageStartY: Float = NEXT_PAGE_START_Y,
        tableHeaderHeight: Float = TABLE_HEADER_HEIGHT,
        maxBodyY: Float = MAX_BODY_Y
    ): List<PaginatedPage<T>> {
        val rawPages = mutableListOf<List<T>>()
        var currentList = mutableListOf<T>()
        var yCursor = page1StartY + tableHeaderHeight

        items.forEach { item ->
            val h = heightOf(item).coerceAtLeast(1f)
            if (yCursor + h > maxBodyY && currentList.isNotEmpty()) {
                rawPages.add(currentList)
                currentList = mutableListOf()
                yCursor = nextPageStartY + tableHeaderHeight
            }
            currentList.add(item)
            yCursor += h
        }
        if (currentList.isNotEmpty() || rawPages.isEmpty()) {
            rawPages.add(currentList)
        }
        val total = rawPages.size
        return rawPages.mapIndexed { idx, pageRows ->
            PaginatedPage(
                pageNumber = idx + 1,
                totalPages = total,
                rows = pageRows
            )
        }
    }

    fun generateDoctorCommissionPdf(context: Context, report: DoctorCommissionReport): File {
        val deptLabel = when (report.departmentFilter) {
            DepartmentFilter.ALL -> "All Departments"
            DepartmentFilter.USG -> "USG Only"
            DepartmentFilter.PATHOLOGY -> "Pathology Only"
            DepartmentFilter.XRAY -> "X-Ray Only"
        }
        val extra = "Dept: $deptLabel  |  Patients: ${report.totalPatients}  |  Overall Pending: ${MoneyUtils.formatPaise(report.overallPendingPaise)}"
        val summary = StatementSummary(
            doctor = report.doctor,
            periodLabel = "${report.fromDate} to ${report.toDate}",
            entries = emptyList(),
            totalTests = report.totalTests,
            totalBilledPaise = report.totalBilledPaise,
            totalCommissionPaise = report.totalCommissionPaise,
            totalPaidPaise = report.paidInRangePaise,
            pendingPaise = report.rangePendingPaise,
            subtitleExtra = extra,
            dateGroups = report.dateGroupsChronological
        )
        return generateDoctorStatementPdf(context, summary)
    }

    fun generateDoctorStatementPdf(context: Context, summary: StatementSummary): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeDocName = summary.doctor.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Doctor" }.take(24)
        val outFile = File(exportDir, "Medico_Statement_${safeDocName}_${System.currentTimeMillis()}.pdf")

        val bodyTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.4f
            typeface = Typeface.DEFAULT
        }
        val rightBodyPaint = TextPaint(bodyTextPaint)

        fun measureRow(row: TableRowData, zebra: Boolean): MeasuredItem.PatientRow {
            val texts = listOf(
                row.srNoCol.ifBlank { "-" },
                row.dateCol.ifBlank { "-" },
                row.daySrCol.ifBlank { "-" },
                row.patientCol.ifBlank { "-" },
                row.testsCol.ifBlank { "-" },
                row.priceCol.ifBlank { "₹0" },
                row.commissionCol.ifBlank { "₹0" }
            )
            val layouts = texts.mapIndexed { idx, txt ->
                val align = if (idx >= 5) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                val paint = if (idx >= 5) rightBodyPaint else bodyTextPaint
                val avail = (colWidths[idx] - 6f).toInt().coerceAtLeast(18)
                val maxLinesForCol = when (idx) {
                    3 -> 4
                    4 -> 10
                    else -> 2
                }
                StaticLayout.Builder.obtain(txt, 0, txt.length, paint, avail)
                    .setAlignment(align)
                    .setLineSpacing(0f, 1.15f)
                    .setIncludePad(false)
                    .setMaxLines(maxLinesForCol)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
            val maxH = layouts.maxOfOrNull { it.height.toFloat() } ?: 14f
            return MeasuredItem.PatientRow(row, layouts, zebra, (maxH + 10f).coerceAtMost(240f))
        }

        val measuredItems: List<MeasuredItem> = if (summary.dateGroups != null) {
            buildSectionedItems(summary.dateGroups).map { sectionItem ->
                when (sectionItem) {
                    is PdfSectionItem.DateHeader -> MeasuredItem.DateHeader(
                        title = "${DateUtils.formatDisplayDate(sectionItem.dateIso)} (${sectionItem.dateIso})  •  ${sectionItem.patientCount} Patients"
                    )
                    is PdfSectionItem.PatientRow -> measureRow(sectionItem.row, sectionItem.zebra)
                    is PdfSectionItem.DateSubtotal -> MeasuredItem.DateSubtotal(
                        label = "Date Subtotal (${sectionItem.patientCount} patients)",
                        billedText = MoneyUtils.formatPaise(sectionItem.totalBilledPaise),
                        commissionText = MoneyUtils.formatPaise(sectionItem.totalCommissionPaise)
                    )
                    is PdfSectionItem.GrandTotal -> MeasuredItem.GrandTotal(
                        label = "GRAND TOTAL (${sectionItem.totalPatients} patients, ${sectionItem.totalTests} tests)",
                        billedText = MoneyUtils.formatPaise(sectionItem.totalBilledPaise),
                        commissionText = MoneyUtils.formatPaise(sectionItem.totalCommissionPaise)
                    )
                }
            }
        } else {
            buildPatientRows(summary.entries).mapIndexed { idx, row ->
                measureRow(row, zebra = idx % 2 == 1)
            }
        }

        val pages = paginateByHeight(
            items = measuredItems,
            heightOf = { it.height }
        )

        val pdfDocument = PdfDocument()

        try {
            pages.forEach { pageObj ->
                val pageNumber = pageObj.pageNumber
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                val page = pdfDocument.startPage(pageInfo)
                var pageFinished = false
                try {
                    val canvas = page.canvas

                    // Always crisp white background
                    canvas.drawColor(Color.WHITE)

                    // Repeated Header per page
                    drawPageHeader(canvas, summary, pageNumber == 1)

                    var y = if (pageNumber == 1) PAGE_1_START_Y else NEXT_PAGE_START_Y
                    drawTableHeader(canvas, y)
                    y += TABLE_HEADER_HEIGHT

                    if (pageObj.rows.isEmpty()) {
                        val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.parseColor("#64748B")
                            textSize = 10f
                        }
                        canvas.drawText("No patient entries in selected period.", MARGIN + 8f, y + 20f, emptyPaint)
                    } else {
                        pageObj.rows.forEach { item ->
                            when (item) {
                                is MeasuredItem.DateHeader -> drawDateHeaderRow(canvas, item, y)
                                is MeasuredItem.PatientRow -> drawMeasuredRow(canvas, item, y)
                                is MeasuredItem.DateSubtotal -> drawDateSubtotalRow(canvas, item, y)
                                is MeasuredItem.GrandTotal -> drawGrandTotalRow(canvas, item, y)
                            }
                            y += item.height
                        }
                    }

                    drawFooter(canvas, pageObj.pageFooterLabel())
                } finally {
                    if (!pageFinished) {
                        pdfDocument.finishPage(page)
                        pageFinished = true
                    }
                }
            }

            FileOutputStream(outFile).use { fos ->
                pdfDocument.writeTo(fos)
                fos.flush()
            }
        } finally {
            pdfDocument.close()
        }

        return outFile
    }

    private fun drawPageHeader(canvas: Canvas, summary: StatementSummary, includeSummaryCards: Boolean) {
        val bannerPaint = Paint().apply { color = Color.parseColor("#0B4F6C") }
        canvas.drawRect(MARGIN, 24f, PAGE_WIDTH - MARGIN, 68f, bannerPaint)

        val labTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D2F1FC")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("MEDICO ULTRASOUND", MARGIN + 12f, 44f, labTitlePaint)
        canvas.drawText("DOCTOR COMMISSION STATEMENT", MARGIN + 12f, 59f, subtitlePaint)

        val rightLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("Period: ${summary.periodLabel}", PAGE_WIDTH - MARGIN - 12f, 48f, rightLabelPaint)

        val docNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val docSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 9f
        }
        val docLine = buildString {
            append("Doctor: ${summary.doctor.name}")
            if (summary.doctor.clinic.isNotBlank()) append("  |  ${summary.doctor.clinic}")
            if (summary.doctor.phone.isNotBlank()) append("  |  ${summary.doctor.phone}")
        }
        val docLayout = StaticLayout.Builder.obtain(docLine, 0, docLine.length, docNamePaint, CONTENT_WIDTH.toInt())
            .setIncludePad(false)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(MARGIN, 78f)
        docLayout.draw(canvas)
        canvas.restore()

        val generatedOn = "Generated: ${DateUtils.formatDisplayDate(DateUtils.todayIso())}"
        canvas.drawText(generatedOn, MARGIN, 108f, docSubPaint)

        if (includeSummaryCards) {
            val boxY = 122f
            val boxH = 54f
            val gap = 6f
            val boxW = (CONTENT_WIDTH - gap * 4) / 5f
            val boxBg = Paint().apply { color = Color.parseColor("#F1F5F9") }
            val boxBorder = Paint().apply {
                color = Color.parseColor("#CBD5E1")
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 7.8f
            }
            val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 10.2f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val metrics = listOf(
                "Total Tests" to summary.totalTests.toString(),
                "Total Billed" to MoneyUtils.formatPaise(summary.totalBilledPaise),
                "Commission" to MoneyUtils.formatPaise(summary.totalCommissionPaise),
                "Paid (Range)" to MoneyUtils.formatPaise(summary.totalPaidPaise),
                "Pending Due" to MoneyUtils.formatPaise(summary.pendingPaise)
            )
            metrics.forEachIndexed { idx, (label, value) ->
                val x = MARGIN + idx * (boxW + gap)
                canvas.drawRoundRect(x, boxY, x + boxW, boxY + boxH, 6f, 6f, boxBg)
                canvas.drawRoundRect(x, boxY, x + boxW, boxY + boxH, 6f, 6f, boxBorder)
                canvas.drawText(label, x + 7f, boxY + 18f, labelPaint)
                valuePaint.color = if (idx == 4 && summary.pendingPaise > 0) {
                    Color.parseColor("#B45309")
                } else {
                    Color.parseColor("#0F172A")
                }
                canvas.drawText(value, x + 7f, boxY + 38f, valuePaint)
            }
            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 8f
            }
            val noteLine = summary.subtitleExtra.ifBlank {
                "Entries shown one row per patient (Opening Balance: ${MoneyUtils.formatPaise(summary.doctor.openingBalancePaise)})"
            }
            canvas.drawText(noteLine, MARGIN, 196f, notePaint)
        }
    }

    private fun drawTableHeader(canvas: Canvas, y: Float) {
        val bgPaint = Paint().apply { color = Color.parseColor("#E2E8F0") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.0f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + TABLE_HEADER_HEIGHT, bgPaint)
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + TABLE_HEADER_HEIGHT, borderPaint)

        var x = MARGIN
        colTitles.forEachIndexed { idx, title ->
            if (idx >= 5) {
                textPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(title, x + colWidths[idx] - 3f, y + 15f, textPaint)
            } else {
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(title, x + 3f, y + 15f, textPaint)
            }
            x += colWidths[idx]
        }
    }

    private fun drawDateHeaderRow(canvas: Canvas, item: MeasuredItem.DateHeader, y: Float) {
        val bgPaint = Paint().apply { color = Color.parseColor("#EFF6FF") }
        val linePaint = Paint().apply {
            color = Color.parseColor("#BFDBFE")
            strokeWidth = 0.8f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B4F6C")
            textSize = 8.6f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, bgPaint)
        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, linePaint)
        canvas.drawText(item.title, MARGIN + 6f, y + 14.5f, textPaint)
    }

    private fun drawMeasuredRow(canvas: Canvas, row: MeasuredItem.PatientRow, y: Float) {
        if (row.zebra) {
            val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + row.height, zebraPaint)
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        canvas.drawLine(MARGIN, y + row.height, PAGE_WIDTH - MARGIN, y + row.height, linePaint)

        var x = MARGIN
        row.layouts.forEachIndexed { idx, layout ->
            canvas.save()
            canvas.translate(x + 3f, y + 5f)
            layout.draw(canvas)
            canvas.restore()
            x += colWidths[idx]
        }
    }

    private fun drawDateSubtotalRow(canvas: Canvas, item: MeasuredItem.DateSubtotal, y: Float) {
        val bgPaint = Paint().apply { color = Color.parseColor("#F1F5F9") }
        val linePaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            strokeWidth = 0.8f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightPaint = Paint(labelPaint).apply {
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, bgPaint)
        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, linePaint)
        canvas.drawText(item.label, MARGIN + 6f, y + 15.5f, labelPaint)

        val priceRightX = PAGE_WIDTH - MARGIN - colWidths[6] - 3f
        val commRightX = PAGE_WIDTH - MARGIN - 3f
        canvas.drawText(item.billedText, priceRightX, y + 15.5f, rightPaint)
        rightPaint.color = Color.parseColor("#0B4F6C")
        canvas.drawText(item.commissionText, commRightX, y + 15.5f, rightPaint)
    }

    private fun drawGrandTotalRow(canvas: Canvas, item: MeasuredItem.GrandTotal, y: Float) {
        val bgPaint = Paint().apply { color = Color.parseColor("#E0F2FE") }
        val linePaint = Paint().apply {
            color = Color.parseColor("#0B4F6C")
            strokeWidth = 1.1f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightPaint = Paint(labelPaint).apply {
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, bgPaint)
        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, linePaint)
        canvas.drawText(item.label, MARGIN + 6f, y + 16.5f, labelPaint)

        val priceRightX = PAGE_WIDTH - MARGIN - colWidths[6] - 3f
        val commRightX = PAGE_WIDTH - MARGIN - 3f
        canvas.drawText(item.billedText, priceRightX, y + 16.5f, rightPaint)
        rightPaint.color = Color.parseColor("#0B4F6C")
        canvas.drawText(item.commissionText, commRightX, y + 16.5f, rightPaint)
    }

    private fun drawFooter(canvas: Canvas, pageLabel: String) {
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        canvas.drawLine(MARGIN, FOOTER_Y - 12f, PAGE_WIDTH - MARGIN, FOOTER_Y - 12f, linePaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 8.2f
        }
        canvas.drawText("Medico Ultrasound — Offline Commission Ledger", MARGIN, FOOTER_Y, footerPaint)
        footerPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(pageLabel, PAGE_WIDTH - MARGIN, FOOTER_Y, footerPaint)
    }
}

