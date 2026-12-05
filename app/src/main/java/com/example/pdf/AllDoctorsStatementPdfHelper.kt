package com.example.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.example.data.model.DepartmentFilter
import com.example.domain.DateUtils
import com.example.domain.DoctorCommissionPatientRow
import com.example.domain.DoctorCommissionReport
import com.example.domain.MoneyUtils
import java.io.File
import java.io.FileOutputStream

object AllDoctorsStatementPdfHelper {
    private const val PAGE_WIDTH = DoctorStatementPdfGenerator.PAGE_WIDTH
    private const val PAGE_HEIGHT = DoctorStatementPdfGenerator.PAGE_HEIGHT
    private const val MARGIN = DoctorStatementPdfGenerator.MARGIN
    private const val CONTENT_WIDTH = DoctorStatementPdfGenerator.CONTENT_WIDTH // 531f
    private const val FOOTER_Y = DoctorStatementPdfGenerator.FOOTER_Y
    private const val MAX_BODY_Y = DoctorStatementPdfGenerator.MAX_BODY_Y
    private const val PAGE_1_START_Y = DoctorStatementPdfGenerator.PAGE_1_START_Y
    private const val NEXT_PAGE_START_Y = DoctorStatementPdfGenerator.NEXT_PAGE_START_Y
    private const val TABLE_HEADER_HEIGHT = DoctorStatementPdfGenerator.TABLE_HEADER_HEIGHT

    // 7 columns for ungrouped All Doctors statement:
    // Sr.(30) + Date(54) + Doctor(94) + Patient(90) + Tests(125) + Price(64) + Comm(74) = 531f
    val flatColWidths = floatArrayOf(30f, 54f, 94f, 90f, 125f, 64f, 74f)
    val flatColTitles = listOf(
        "Sr. No.",
        "Date",
        "Doctor",
        "Patient Name",
        "Tests Performed",
        "Total Price",
        "Total Commission"
    )

    // 6 columns for grouped-by-doctor All Doctors statement (no Doctor column):
    // Sr.(34) + Date(62) + Patient(116) + Tests(175) + Price(70) + Comm(74) = 531f
    val groupedColWidths = DoctorStatementPdfGenerator.colWidths
    val groupedColTitles = DoctorStatementPdfGenerator.colTitles

    data class FlatTableRowData(
        val srNoCol: String,
        val dateCol: String,
        val doctorNameCol: String,
        val doctorAddressCol: String,
        val patientCol: String,
        val testsCol: String,
        val priceCol: String,
        val commissionCol: String
    )

    sealed class FlatPdfItem {
        data class PatientRow(
            val row: FlatTableRowData,
            val zebra: Boolean
        ) : FlatPdfItem()

        data class GrandTotal(
            val totalDoctors: Int,
            val totalPatients: Int,
            val totalTests: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long
        ) : FlatPdfItem()
    }

    sealed class GroupedPdfItem {
        data class DoctorHeading(
            val doctorName: String,
            val address: String,
            val patientCount: Int,
            val testCount: Int
        ) : GroupedPdfItem()

        data class PatientRow(
            val perDoctorSrNo: Int,
            val row: DoctorStatementPdfGenerator.TableRowData,
            val zebra: Boolean
        ) : GroupedPdfItem()

        data class DoctorTotal(
            val doctorName: String,
            val patientCount: Int,
            val testCount: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long
        ) : GroupedPdfItem()

        data class GrandTotal(
            val totalDoctors: Int,
            val totalPatients: Int,
            val totalTests: Int,
            val totalBilledPaise: Long,
            val totalCommissionPaise: Long
        ) : GroupedPdfItem()
    }

    fun buildAllDoctorsFlatItems(report: DoctorCommissionReport): List<FlatPdfItem> {
        val sortedRows = report.dateGroupsChronological
            .sortedBy { it.dateIso }
            .flatMap { it.rows }
            .sortedWith(
                compareBy<DoctorCommissionPatientRow> { it.entryDate }
                    .thenBy { it.doctorName.trim().lowercase() }
                    .thenBy { it.doctorAddress.trim().lowercase() }
                    .thenBy { it.serialNo }
            )
        if (sortedRows.isEmpty()) return emptyList()

        val out = ArrayList<FlatPdfItem>(sortedRows.size + 1)
        sortedRows.forEachIndexed { idx, row ->
            val sr = idx + 1
            out.add(
                FlatPdfItem.PatientRow(
                    row = FlatTableRowData(
                        srNoCol = sr.toString(),
                        dateCol = row.entryDate,
                        doctorNameCol = row.doctorName.ifBlank { "-" },
                        doctorAddressCol = row.doctorAddress,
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
            FlatPdfItem.GrandTotal(
                totalDoctors = report.totalDoctors,
                totalPatients = report.totalPatients,
                totalTests = report.totalTests,
                totalBilledPaise = report.totalBilledPaise,
                totalCommissionPaise = report.totalCommissionPaise
            )
        )
        return out
    }

    fun buildAllDoctorsGroupedItems(report: DoctorCommissionReport): List<GroupedPdfItem> {
        val sortedDocs = report.doctorGroups
            .filter { it.rows.isNotEmpty() }
            .sortedWith(
                compareBy<com.example.domain.DoctorCommissionDoctorGroup> { it.doctor.name.trim().lowercase() }
                    .thenBy { it.doctor.clinic.trim().lowercase() }
            )
        if (sortedDocs.isEmpty()) return emptyList()

        val out = mutableListOf<GroupedPdfItem>()
        sortedDocs.forEach { docGroup ->
            out.add(
                GroupedPdfItem.DoctorHeading(
                    doctorName = docGroup.doctor.name,
                    address = docGroup.doctor.clinic,
                    patientCount = docGroup.patientCount,
                    testCount = docGroup.testCount
                )
            )
            docGroup.rows
                .sortedWith(
                    compareBy<DoctorCommissionPatientRow> { it.entryDate }
                        .thenBy { it.serialNo }
                )
                .forEachIndexed { idx, row ->
                    val perDocSr = idx + 1
                    out.add(
                        GroupedPdfItem.PatientRow(
                            perDoctorSrNo = perDocSr,
                            row = DoctorStatementPdfGenerator.TableRowData(
                                srNoCol = perDocSr.toString(),
                                dateCol = row.entryDate,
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
                GroupedPdfItem.DoctorTotal(
                    doctorName = docGroup.doctor.name,
                    patientCount = docGroup.patientCount,
                    testCount = docGroup.testCount,
                    totalBilledPaise = docGroup.totalBilledPaise,
                    totalCommissionPaise = docGroup.totalCommissionPaise
                )
            )
        }
        out.add(
            GroupedPdfItem.GrandTotal(
                totalDoctors = report.totalDoctors,
                totalPatients = report.totalPatients,
                totalTests = report.totalTests,
                totalBilledPaise = report.totalBilledPaise,
                totalCommissionPaise = report.totalCommissionPaise
            )
        )
        return out
    }

    fun <T> paginateAllDoctorsGroupedItems(
        items: List<T>,
        heightOf: (T) -> Float,
        isHeading: (T) -> Boolean,
        isTrailingSummary: (T) -> Boolean
    ): List<DoctorStatementPdfGenerator.PaginatedPage<T>> {
        return AllDoctorsPdfGenerator.paginateDetailedItems(
            items = items,
            heightOf = heightOf,
            isHeading = isHeading,
            isTrailingSummary = isTrailingSummary,
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y
        )
    }

    private sealed class MeasuredFlat {
        abstract val height: Float

        data class PatientRow(
            val layouts: List<StaticLayout>,
            val zebra: Boolean,
            override val height: Float
        ) : MeasuredFlat()

        data class GrandTotal(
            val label: String,
            val billedText: String,
            val commissionText: String,
            override val height: Float = 26f
        ) : MeasuredFlat()
    }

    private sealed class MeasuredGrouped {
        abstract val height: Float

        data class DoctorHeading(
            val layout: StaticLayout,
            val rightMeta: String,
            override val height: Float
        ) : MeasuredGrouped()

        data class PatientRow(
            val layouts: List<StaticLayout>,
            val zebra: Boolean,
            override val height: Float
        ) : MeasuredGrouped()

        data class DoctorTotal(
            val label: String,
            val billedText: String,
            val commissionText: String,
            override val height: Float = 23f
        ) : MeasuredGrouped()

        data class GrandTotal(
            val label: String,
            val billedText: String,
            val commissionText: String,
            override val height: Float = 26f
        ) : MeasuredGrouped()
    }

    fun generatePdf(
        context: Context,
        report: DoctorCommissionReport,
        groupByDoctor: Boolean
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val modeTag = if (groupByDoctor) "Grouped" else "Flat"
        val outFile = File(exportDir, "Medico_Statement_AllDoctors_${modeTag}_${System.currentTimeMillis()}.pdf")

        return if (groupByDoctor) {
            generateGroupedPdf(outFile, report)
        } else {
            generateFlatPdf(outFile, report)
        }
    }

    private fun generateFlatPdf(outFile: File, report: DoctorCommissionReport): File {
        val bodyTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.0f
            typeface = Typeface.DEFAULT
        }
        val rightBodyPaint = TextPaint(bodyTextPaint)

        fun buildDoctorCellText(name: String, address: String): CharSequence {
            if (address.isBlank()) return name
            val ssb = SpannableStringBuilder(name).append("\n").append(address)
            ssb.setSpan(
                StyleSpan(Typeface.BOLD),
                0,
                name.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val addrStart = name.length + 1
            ssb.setSpan(
                RelativeSizeSpan(0.84f),
                addrStart,
                ssb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                ForegroundColorSpan(Color.parseColor("#475569")),
                addrStart,
                ssb.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            return ssb
        }

        fun measureFlatRow(row: FlatTableRowData, zebra: Boolean): MeasuredFlat.PatientRow {
            val doctorCharSeq = buildDoctorCellText(
                row.doctorNameCol.ifBlank { "-" },
                row.doctorAddressCol.trim()
            )
            val cells: List<CharSequence> = listOf(
                row.srNoCol.ifBlank { "-" },
                row.dateCol.ifBlank { "-" },
                doctorCharSeq,
                row.patientCol.ifBlank { "-" },
                row.testsCol.ifBlank { "-" },
                row.priceCol.ifBlank { "₹0" },
                row.commissionCol.ifBlank { "₹0" }
            )
            val layouts = cells.mapIndexed { idx, txt ->
                val align = if (idx >= 5) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                val paint = if (idx >= 5) rightBodyPaint else bodyTextPaint
                val avail = (flatColWidths[idx] - 6f).toInt().coerceAtLeast(16)
                val maxLinesForCol = when (idx) {
                    2 -> 4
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
            return MeasuredFlat.PatientRow(layouts, zebra, (maxH + 10f).coerceAtMost(240f))
        }

        val measuredItems = buildAllDoctorsFlatItems(report).map { item ->
            when (item) {
                is FlatPdfItem.PatientRow -> measureFlatRow(item.row, item.zebra)
                is FlatPdfItem.GrandTotal -> MeasuredFlat.GrandTotal(
                    label = "GRAND TOTAL (${item.totalDoctors} doctors, ${item.totalPatients} patients, ${item.totalTests} tests)",
                    billedText = MoneyUtils.formatPaise(item.totalBilledPaise),
                    commissionText = MoneyUtils.formatPaise(item.totalCommissionPaise)
                )
            }
        }

        val mainPages = DoctorStatementPdfGenerator.paginateByHeight(
            items = measuredItems,
            heightOf = { it.height },
            isTrailingSummary = { it is MeasuredFlat.GrandTotal }
        )

        val pages = PdfAccountAndPaymentsHelper.appendTrailingSections(
            mainPages = mainPages,
            mainHeightOf = { it.height },
            accountSummary = report.accountSummary,
            payments = report.paymentsInRange,
            contentWidth = CONTENT_WIDTH,
            showDoctorColumn = true,
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y
        )

        val pdfDocument = PdfDocument()
        try {
            pages.forEach { pageObj ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageObj.pageNumber).create()
                val page = pdfDocument.startPage(pageInfo)
                try {
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    drawHeader(canvas, report, includeSummaryCards = (pageObj.pageNumber == 1), groupByDoctor = false)

                    var y = if (pageObj.pageNumber == 1) PAGE_1_START_Y else NEXT_PAGE_START_Y
                    val drawMainHeader = pageObj.mainItems.isNotEmpty() || (pageObj.pageNumber == 1 && measuredItems.isEmpty())
                    if (drawMainHeader) {
                        drawTableHeader(canvas, y, flatColTitles, flatColWidths, rightAlignFromIndex = 5)
                        y += TABLE_HEADER_HEIGHT

                        if (pageObj.mainItems.isEmpty()) {
                            drawEmptyMessage(canvas, y)
                            y += 36f
                        } else {
                            pageObj.mainItems.forEach { item ->
                                when (item) {
                                    is MeasuredFlat.PatientRow -> drawRowLayouts(canvas, item.layouts, flatColWidths, item.zebra, item.height, y)
                                    is MeasuredFlat.GrandTotal -> drawGrandTotalRow(
                                        canvas = canvas,
                                        label = item.label,
                                        billedText = item.billedText,
                                        commissionText = item.commissionText,
                                        labelX = MARGIN + flatColWidths[0] + flatColWidths[1] + 3f,
                                        lastColWidth = flatColWidths.last(),
                                        height = item.height,
                                        y = y
                                    )
                                }
                                y += item.height
                            }
                            y += 10f
                        }
                    }

                    if (pageObj.trailingItems.isNotEmpty()) {
                        PdfAccountAndPaymentsHelper.drawTrailingItems(
                            canvas = canvas,
                            items = pageObj.trailingItems,
                            margin = MARGIN,
                            pageWidth = PAGE_WIDTH,
                            startY = y
                        )
                    }

                    drawFooter(canvas, pageObj.pageFooterLabel())
                } finally {
                    pdfDocument.finishPage(page)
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

    private fun generateGroupedPdf(outFile: File, report: DoctorCommissionReport): File {
        val bodyTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.4f
            typeface = Typeface.DEFAULT
        }
        val rightBodyPaint = TextPaint(bodyTextPaint)
        val headingTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B4F6C")
            textSize = 9.0f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        fun measureHeading(item: GroupedPdfItem.DoctorHeading): MeasuredGrouped.DoctorHeading {
            val ssb = SpannableStringBuilder(item.doctorName)
            if (item.address.isNotBlank()) {
                val addrStart = ssb.length
                ssb.append("  —  ").append(item.address)
                ssb.setSpan(
                    StyleSpan(Typeface.NORMAL),
                    addrStart,
                    ssb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                ssb.setSpan(
                    RelativeSizeSpan(0.88f),
                    addrStart,
                    ssb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                ssb.setSpan(
                    ForegroundColorSpan(Color.parseColor("#475569")),
                    addrStart,
                    ssb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            val avail = (CONTENT_WIDTH - 120f).toInt().coerceAtLeast(160)
            val layout = StaticLayout.Builder.obtain(ssb, 0, ssb.length, headingTextPaint, avail)
                .setIncludePad(false)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            val h = (layout.height + 10f).coerceAtLeast(24f)
            return MeasuredGrouped.DoctorHeading(
                layout = layout,
                rightMeta = "${item.patientCount} pts • ${item.testCount} tests",
                height = h
            )
        }

        fun measureGroupedRow(row: DoctorStatementPdfGenerator.TableRowData, zebra: Boolean): MeasuredGrouped.PatientRow {
            val texts = listOf(
                row.srNoCol.ifBlank { "-" },
                row.dateCol.ifBlank { "-" },
                row.patientCol.ifBlank { "-" },
                row.testsCol.ifBlank { "-" },
                row.priceCol.ifBlank { "₹0" },
                row.commissionCol.ifBlank { "₹0" }
            )
            val layouts = texts.mapIndexed { idx, txt ->
                val align = if (idx >= 4) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                val paint = if (idx >= 4) rightBodyPaint else bodyTextPaint
                val avail = (groupedColWidths[idx] - 6f).toInt().coerceAtLeast(18)
                val maxLinesForCol = when (idx) {
                    2 -> 4
                    3 -> 10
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
            return MeasuredGrouped.PatientRow(layouts, zebra, (maxH + 10f).coerceAtMost(240f))
        }

        val measuredItems = buildAllDoctorsGroupedItems(report).map { item ->
            when (item) {
                is GroupedPdfItem.DoctorHeading -> measureHeading(item)
                is GroupedPdfItem.PatientRow -> measureGroupedRow(item.row, item.zebra)
                is GroupedPdfItem.DoctorTotal -> MeasuredGrouped.DoctorTotal(
                    label = "Doctor Total (${item.patientCount} patients, ${item.testCount} tests)",
                    billedText = MoneyUtils.formatPaise(item.totalBilledPaise),
                    commissionText = MoneyUtils.formatPaise(item.totalCommissionPaise)
                )
                is GroupedPdfItem.GrandTotal -> MeasuredGrouped.GrandTotal(
                    label = "GRAND TOTAL (${item.totalDoctors} doctors, ${item.totalPatients} patients, ${item.totalTests} tests)",
                    billedText = MoneyUtils.formatPaise(item.totalBilledPaise),
                    commissionText = MoneyUtils.formatPaise(item.totalCommissionPaise)
                )
            }
        }

        val mainPages = paginateAllDoctorsGroupedItems(
            items = measuredItems,
            heightOf = { it.height },
            isHeading = { it is MeasuredGrouped.DoctorHeading },
            isTrailingSummary = { it is MeasuredGrouped.GrandTotal }
        )

        val pages = PdfAccountAndPaymentsHelper.appendTrailingSections(
            mainPages = mainPages,
            mainHeightOf = { it.height },
            accountSummary = report.accountSummary,
            payments = report.paymentsInRange,
            contentWidth = CONTENT_WIDTH,
            showDoctorColumn = true,
            page1StartY = PAGE_1_START_Y,
            nextPageStartY = NEXT_PAGE_START_Y,
            tableHeaderHeight = TABLE_HEADER_HEIGHT,
            maxBodyY = MAX_BODY_Y
        )

        val headingBgPaint = Paint().apply { color = Color.parseColor("#EFF6FF") }
        val headingAccentPaint = Paint().apply { color = Color.parseColor("#0B4F6C") }
        val headingMetaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 7.8f
            textAlign = Paint.Align.RIGHT
        }
        val docTotalBgPaint = Paint().apply { color = Color.parseColor("#F1F5F9") }
        val docTotalLinePaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            strokeWidth = 0.8f
        }
        val docTotalLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val docTotalRightPaint = Paint(docTotalLabelPaint).apply { textAlign = Paint.Align.RIGHT }

        val pdfDocument = PdfDocument()
        try {
            pages.forEach { pageObj ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageObj.pageNumber).create()
                val page = pdfDocument.startPage(pageInfo)
                try {
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    drawHeader(canvas, report, includeSummaryCards = (pageObj.pageNumber == 1), groupByDoctor = true)

                    var y = if (pageObj.pageNumber == 1) PAGE_1_START_Y else NEXT_PAGE_START_Y
                    val drawMainHeader = pageObj.mainItems.isNotEmpty() || (pageObj.pageNumber == 1 && measuredItems.isEmpty())
                    if (drawMainHeader) {
                        drawTableHeader(canvas, y, groupedColTitles, groupedColWidths, rightAlignFromIndex = 4)
                        y += TABLE_HEADER_HEIGHT

                        if (pageObj.mainItems.isEmpty()) {
                            drawEmptyMessage(canvas, y)
                            y += 36f
                        } else {
                            pageObj.mainItems.forEach { item ->
                                when (item) {
                                    is MeasuredGrouped.DoctorHeading -> {
                                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, headingBgPaint)
                                        canvas.drawRect(MARGIN, y, MARGIN + 3f, y + item.height, headingAccentPaint)
                                        canvas.save()
                                        canvas.translate(MARGIN + 8f, y + 5f)
                                        item.layout.draw(canvas)
                                        canvas.restore()
                                        canvas.drawText(item.rightMeta, PAGE_WIDTH - MARGIN - 6f, y + item.height / 2f + 3f, headingMetaPaint)
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, docTotalLinePaint)
                                    }
                                    is MeasuredGrouped.PatientRow -> drawRowLayouts(canvas, item.layouts, groupedColWidths, item.zebra, item.height, y)
                                    is MeasuredGrouped.DoctorTotal -> {
                                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + item.height, docTotalBgPaint)
                                        canvas.drawLine(MARGIN, y + item.height, PAGE_WIDTH - MARGIN, y + item.height, docTotalLinePaint)
                                        val labelX = MARGIN + groupedColWidths[0] + groupedColWidths[1] + 3f
                                        canvas.drawText(item.label, labelX, y + 15f, docTotalLabelPaint)
                                        val priceRightX = PAGE_WIDTH - MARGIN - groupedColWidths.last() - 3f
                                        val commRightX = PAGE_WIDTH - MARGIN - 3f
                                        canvas.drawText(item.billedText, priceRightX, y + 15f, docTotalRightPaint)
                                        canvas.drawText(item.commissionText, commRightX, y + 15f, docTotalRightPaint)
                                    }
                                    is MeasuredGrouped.GrandTotal -> drawGrandTotalRow(
                                        canvas = canvas,
                                        label = item.label,
                                        billedText = item.billedText,
                                        commissionText = item.commissionText,
                                        labelX = MARGIN + groupedColWidths[0] + groupedColWidths[1] + 3f,
                                        lastColWidth = groupedColWidths.last(),
                                        height = item.height,
                                        y = y
                                    )
                                }
                                y += item.height
                            }
                            y += 10f
                        }
                    }

                    if (pageObj.trailingItems.isNotEmpty()) {
                        PdfAccountAndPaymentsHelper.drawTrailingItems(
                            canvas = canvas,
                            items = pageObj.trailingItems,
                            margin = MARGIN,
                            pageWidth = PAGE_WIDTH,
                            startY = y
                        )
                    }

                    drawFooter(canvas, pageObj.pageFooterLabel())
                } finally {
                    pdfDocument.finishPage(page)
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

    private fun drawHeader(
        canvas: Canvas,
        report: DoctorCommissionReport,
        includeSummaryCards: Boolean,
        groupByDoctor: Boolean
    ) {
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
        canvas.drawText("Period: ${report.fromDate} to ${report.toDate}", PAGE_WIDTH - MARGIN - 12f, 48f, rightLabelPaint)

        val docNamePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val docSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 9f
        }
        val docLine = if (groupByDoctor) "Doctor: All Doctors  |  Grouped by Doctor" else "Doctor: All Doctors"
        canvas.drawText(docLine, MARGIN, 91f, docNamePaint)

        val deptLabel = when (report.departmentFilter) {
            DepartmentFilter.ALL -> null
            DepartmentFilter.USG -> "USG Only"
            DepartmentFilter.PATHOLOGY -> "Pathology Only"
            DepartmentFilter.XRAY -> "X-Ray Only"
        }
        val generatedOn = buildString {
            append("Generated: ${DateUtils.formatDisplayDate(DateUtils.todayIso())}")
            if (deptLabel != null) append("  |  Dept: $deptLabel")
        }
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
            val fifthLabel = MoneyUtils.pendingLabelFor(report.overallPendingPaise, "Pending Due", compact = true)
            val fifthValue = MoneyUtils.formatBalanceCell(report.overallPendingPaise, compact = true)
            val metrics = listOf(
                "Total Tests" to report.totalTests.toString(),
                "Total Billed" to MoneyUtils.formatPaise(report.totalBilledPaise),
                "Commission" to MoneyUtils.formatPaise(report.totalCommissionPaise),
                "Paid (Range)" to MoneyUtils.formatPaise(report.paidInRangePaise),
                fifthLabel to fifthValue
            )
            metrics.forEachIndexed { idx, (label, value) ->
                val x = MARGIN + idx * (boxW + gap)
                canvas.drawRoundRect(x, boxY, x + boxW, boxY + boxH, 6f, 6f, boxBg)
                canvas.drawRoundRect(x, boxY, x + boxW, boxY + boxH, 6f, 6f, boxBorder)
                canvas.drawText(label, x + 7f, boxY + 18f, labelPaint)
                valuePaint.color = when {
                    idx == 4 && report.overallPendingPaise > 0L -> Color.parseColor("#B45309")
                    idx == 4 && report.overallPendingPaise <= 0L -> Color.parseColor("#047857")
                    else -> Color.parseColor("#0F172A")
                }
                val fitted = TextUtils.ellipsize(value, TextPaint(valuePaint), boxW - 12f, TextUtils.TruncateAt.END).toString()
                canvas.drawText(fitted, x + 7f, boxY + 38f, valuePaint)
            }
            val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 8f
            }
            val pendingInfo = if (report.overallPendingPaise < 0L) {
                "Overall Overpaid: ${MoneyUtils.formatPaise(-report.overallPendingPaise)}"
            } else {
                "Overall Pending: ${MoneyUtils.formatPaise(report.overallPendingPaise)}"
            }
            val infoLine = "Doctors: ${report.totalDoctors}  |  Patients: ${report.totalPatients}  |  $pendingInfo"
            canvas.drawText(infoLine, MARGIN, 196f, notePaint)
        }
    }

    private fun drawTableHeader(
        canvas: Canvas,
        y: Float,
        colTitles: List<String>,
        colWidths: FloatArray,
        rightAlignFromIndex: Int
    ) {
        val bgPaint = Paint().apply { color = Color.parseColor("#E2E8F0") }
        val borderPaint = Paint().apply {
            color = Color.parseColor("#94A3B8")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + TABLE_HEADER_HEIGHT, bgPaint)
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + TABLE_HEADER_HEIGHT, borderPaint)

        var x = MARGIN
        colTitles.forEachIndexed { idx, title ->
            if (idx >= rightAlignFromIndex) {
                textPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(title, x + colWidths[idx] - 3f, y + 15f, textPaint)
            } else {
                textPaint.textAlign = Paint.Align.LEFT
                canvas.drawText(title, x + 3f, y + 15f, textPaint)
            }
            x += colWidths[idx]
        }
    }

    private fun drawRowLayouts(
        canvas: Canvas,
        layouts: List<StaticLayout>,
        colWidths: FloatArray,
        zebra: Boolean,
        height: Float,
        y: Float
    ) {
        if (zebra) {
            val zebraPaint = Paint().apply { color = Color.parseColor("#F8FAFC") }
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + height, zebraPaint)
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.6f
        }
        canvas.drawLine(MARGIN, y + height, PAGE_WIDTH - MARGIN, y + height, linePaint)

        var x = MARGIN
        layouts.forEachIndexed { idx, layout ->
            canvas.save()
            canvas.translate(x + 3f, y + 5f)
            layout.draw(canvas)
            canvas.restore()
            x += colWidths[idx]
        }
    }

    private fun drawGrandTotalRow(
        canvas: Canvas,
        label: String,
        billedText: String,
        commissionText: String,
        labelX: Float,
        lastColWidth: Float,
        height: Float,
        y: Float
    ) {
        val bgPaint = Paint().apply { color = Color.parseColor("#E0F2FE") }
        val linePaint = Paint().apply {
            color = Color.parseColor("#0B4F6C")
            strokeWidth = 1.1f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightPaint = Paint(labelPaint).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + height, bgPaint)
        canvas.drawLine(MARGIN, y + height, PAGE_WIDTH - MARGIN, y + height, linePaint)
        canvas.drawText(label, labelX, y + 16.5f, labelPaint)

        val priceRightX = PAGE_WIDTH - MARGIN - lastColWidth - 3f
        val commRightX = PAGE_WIDTH - MARGIN - 3f
        canvas.drawText(billedText, priceRightX, y + 16.5f, rightPaint)
        rightPaint.color = Color.parseColor("#0B4F6C")
        canvas.drawText(commissionText, commRightX, y + 16.5f, rightPaint)
    }

    private fun drawEmptyMessage(canvas: Canvas, y: Float) {
        val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 10f
        }
        canvas.drawText("No patient entries in selected period.", MARGIN + 8f, y + 20f, emptyPaint)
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
