package com.radafiq.data.backup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.CustomerSettlementEntry
import com.radafiq.data.models.SavingsEntry
import com.radafiq.data.models.LedgerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.coroutineContext

internal data class StatementStyle(
    val background: Int,
    val surface: Int,
    val raisedSurface: Int,
    val text: Int,
    val mutedText: Int,
    val outline: Int,
    val primary: Int,
    val secondary: Int,
    val warning: Int,
    val error: Int,
    val body: Typeface,
    val emphasis: Typeface,
    val headline: Typeface
)

internal enum class StatementFormat(val mimeType: String) {
    PDF("application/pdf"),
    PNG("image/png")
}

internal data class StatementRow(
    val transactions: List<CustomerTransaction>,
    val amount: Double,
    val runningBalance: Double
)

private val CustomerTransaction.outstanding: Double
    get() = if (isSettled) 0.0 else (amount - partialPaidAmount).coerceAtLeast(0.0)

internal fun statementRows(
    transactions: List<CustomerTransaction>,
    includeSettled: Boolean
): List<StatementRow> {
    val ordered = transactions.asSequence()
        .filter { it.isVisibleInTransactions() }
        .distinctBy { it.id }
        .sortedWith(compareBy<CustomerTransaction> { it.transactionDate }.thenBy { it.createdAt })

    var balance = 0.0
    return ordered.groupBy { transaction ->
        if (transaction.isSplit) "split:${transaction.splitGroupId}" else "transaction:${transaction.id}"
    }.values.filter { includeSettled || it.any { transaction -> !transaction.isSettled } }
        .map { group ->
            val outstanding = group.sumOf { it.outstanding }
            balance += outstanding
            StatementRow(group, group.sumOf { it.amount }, balance)
        }
}

internal class StatementGenerator(
    private val context: Context,
    private val statementStyle: StatementStyle
) {
    suspend fun generateActivityLog(entries: List<LedgerActivity>, zone: ZoneId): Result<List<Uri>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(entries.isNotEmpty())
                val width = 595
                val height = 842
                val left = 40f
                val right = width - left
                val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = statementStyle.headline
                    textSize = 24f
                    color = statementStyle.text
                }
                val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = statementStyle.emphasis
                    textSize = 11f
                    color = statementStyle.text
                }
                val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = statementStyle.body
                    textSize = 10f
                    color = statementStyle.mutedText
                }
                val timestamp = Paint(detail).apply { textAlign = Paint.Align.RIGHT }
                val surface = Paint().apply { color = statementStyle.surface }

                val document = PdfDocument()
                val pdf = try {
                    var pageNumber = 0
                    var top = 76f
                    fun newPage(): PdfDocument.Page {
                        top = 76f
                        pageNumber++
                        val page = document.startPage(PdfDocument.PageInfo.Builder(width, height, pageNumber).create())
                        page.canvas.drawColor(statementStyle.background)
                        page.canvas.drawText("Activity log", left, 56f, heading)
                        page.canvas.drawText("Page $pageNumber", right, 812f, timestamp)
                        return page
                    }

                    var page = newPage()
                    try {
                        for (entry in entries) {
                            coroutineContext.ensureActive()
                            val lines = entry.detailLines(::formatMoney).flatMap { text ->
                                wrapText(text, right - left - 24f, detail)
                            }
                            var offset = 0
                            do {
                                val remaining = lines.size - offset
                                // Keep normal entries together. A long edit can continue on another page.
                                if (top + 23f + 14f * minOf(remaining, 49) > 790f) {
                                    document.finishPage(page)
                                    page = newPage()
                                }
                                val count = minOf(remaining, ((790f - top - 23f) / 14f).toInt())
                                val height = 23f + 14f * count
                                val canvas = page.canvas
                                val label = entry.action.label + if (offset > 0) " (continued)" else ""
                                canvas.drawRoundRect(RectF(left, top, right, top + height), 8f, 8f, surface)
                                canvas.drawText(label, left + 12f, top + 15f, title)
                                canvas.drawText(entry.formattedTime(zone), right - 12f, top + 15f, timestamp)
                                repeat(count) { index ->
                                    canvas.drawText(lines[offset + index], left + 12f, top + 29f + index * 14f, detail)
                                }
                                top += height + 6f
                                offset += count
                            } while (offset < lines.size)
                        }
                    } finally {
                        document.finishPage(page)
                    }
                    writePdf(document, "activity_log_")
                } finally {
                    document.close()
                }
                sharePdf(pdf)
            }
        }

    suspend fun generateStatement(
        customer: CustomerSummary,
        generatedByName: String = "Radafiq User",
        format: StatementFormat = StatementFormat.PDF,
        includeSettled: Boolean = true,
        includeEmiDetails: Boolean = true,
        includeSettlementHistory: Boolean = true,
        includeSavingsDetails: Boolean = true,
        settlementHistory: List<CustomerSettlementEntry>? = null,
        savingsEntries: List<SavingsEntry>? = null,
        imageViewport: StatementImageViewport? = null
    ): Result<List<Uri>> {
        return withContext(Dispatchers.IO) {
            runCatching {
                val transactions = customer.transactions.map { transaction ->
                    val description = if (transaction.isEmi) {
                        transaction.name.substringBefore(" — EMI ")
                    } else {
                        transaction.name
                    }.trim()
                    // Older records can use the settlement destination as their description.
                    if (description.isBlank() || listOf(transaction.accountName, transaction.personName, transaction.accountId)
                            .any { description.equals(it.trim(), ignoreCase = true) }) {
                        transaction.copy(name = if (transaction.isEmi) "Installment" else "Transaction")
                    } else {
                        transaction
                    }
                }
                val rows = statementRows(transactions, includeSettled)
                val installments = if (includeEmiDetails) transactions.filter { it.isEmi } else emptyList()
                val history = if (includeSettlementHistory && !settlementHistory.isNullOrEmpty()) {
                    val transactionsById = transactions.associateBy { it.id }
                    settlementHistory.sortedByDescending { it.timestamp }.map { entry ->
                        entry.copy(transactionName = transactionsById[entry.base.transactionId]?.name ?: "Transaction")
                    }
                } else emptyList()
                val savings = if (includeSavingsDetails) {
                    (savingsEntries ?: customer.savingsEntries).map { entry ->
                        if (entry.note.trim().equals(entry.bankAccountName.trim(), ignoreCase = true)) {
                            entry.copy(note = "")
                        } else {
                            entry
                        }
                    }
                } else emptyList()
                if (format == StatementFormat.PNG) {
                    return@runCatching StatementImageRenderer(
                        context, statementStyle, imageViewport ?: StatementImageViewport.from(context)
                    ).render(
                        customer = customer,
                        rows = rows,
                        includeSettled = includeSettled,
                        installments = installments.sortedBy { it.transactionDate },
                        history = history,
                        savings = savings
                    )
                }
                val regular = statementStyle.body
                val bold = statementStyle.emphasis
                val safeName = customer.name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
                    .trim('_', '.').take(60).ifBlank { "customer" }
                val pdfDocument = PdfDocument()
                val pageWidth  = 595
                val pageHeight = 842
                var pageNumber = 1
                var yPosition  = 0

                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                var page   = pdfDocument.startPage(pageInfo)
                var canvas = page.canvas

                canvas.drawColor(statementStyle.background)

                fun nextPage(): Canvas {
                    drawFooter(canvas, pageNumber, pageHeight, generatedByName, regular)
                    pdfDocument.finishPage(page)
                    pageNumber++
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    canvas.drawColor(statementStyle.background)
                    return canvas
                }

                yPosition = drawHeader(canvas, customer, pageWidth, 32, regular, bold)
                yPosition += 18

                val effectiveTotal = rows.sumOf { it.amount }
                val effectiveBalance = rows.lastOrNull()?.runningBalance ?: 0.0
                val effectivePaid = effectiveTotal - effectiveBalance

                yPosition = drawSummary(canvas, effectiveTotal, effectivePaid, effectiveBalance, pageWidth, yPosition, regular, bold)
                yPosition += 18

                yPosition = drawDuesSummary(canvas, rows.map { it.transactions }, pageWidth, yPosition, regular, bold)
                yPosition += 18

                if (rows.isNotEmpty()) {
                    val label = if (includeSettled) "All Transactions" else "Unsettled Transactions"
                    yPosition = drawSectionHeader(canvas, "$label (${rows.size})", pageWidth, yPosition, bold) + 8
                    for (row in rows) {
                        if (yPosition > pageHeight - 110) {
                            nextPage()
                            yPosition = 40
                        }
                        yPosition = if (row.transactions.size > 1) {
                            drawSplitTransactionRow(canvas, row, pageWidth, yPosition, regular, bold)
                        } else {
                            drawTransactionRow(canvas, row, pageWidth, yPosition, regular, bold)
                        }
                    }
                    yPosition += 12
                }

                // EMI schedule
                if (installments.isNotEmpty()) {
                    yPosition = drawEmiSchedule(
                        canvas, installments, pageWidth, pageHeight, yPosition + 16, regular, bold, ::nextPage
                    )
                }

                // Settlement history
                if (history.isNotEmpty()) {
                    yPosition += 12
                    if (yPosition > pageHeight - 160) {
                        nextPage()
                        yPosition = 40
                    }
                    yPosition = drawSectionHeader(canvas, "Settlement History", pageWidth, yPosition, bold)
                    yPosition += 8

                    // Hoisted paints for settlement history rows
                    val shRowFillPaint = Paint().apply { color = statementStyle.surface }
                    val shDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; typeface = bold; color = statementStyle.mutedText }
                    val shNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; typeface = bold; color = statementStyle.text }
                    val shLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; typeface = regular; color = statementStyle.mutedText }
                    val shSepPaint = Paint().apply { strokeWidth = 0.5f; color = statementStyle.outline }
                    for (entry in history) {
                        if (yPosition > pageHeight - 90) {
                            nextPage()
                            yPosition = 40
                        }
                        yPosition = drawSettlementHistoryRow(canvas, entry, pageWidth, yPosition, regular, bold, shRowFillPaint, shDatePaint, shNamePaint, shLabelPaint, shSepPaint)
                    }
                    yPosition += 8
                }

                // Savings details
                if (savings.isNotEmpty()) {
                    yPosition += 12
                    if (yPosition > pageHeight - 180) {
                        nextPage()
                        yPosition = 40
                    }
                    drawSavingsSection(canvas, savings, pageWidth, pageHeight, yPosition, regular, bold, ::nextPage)
                }

                drawFooter(canvas, pageNumber, pageHeight, generatedByName, regular)
                pdfDocument.finishPage(page)

                val pdf = try {
                    writePdf(pdfDocument, "statement_${safeName}_")
                } finally {
                    pdfDocument.close()
                }
                sharePdf(pdf)
            }
        }
    }

    private fun writePdf(document: PdfDocument, prefix: String): File {
        val statements = File(context.cacheDir, "statements")
        check(statements.isDirectory || statements.mkdirs() || statements.isDirectory) {
            "Could not prepare statement storage."
        }
        val file = File.createTempFile(prefix, ".pdf", statements)
        try {
            file.outputStream().use(document::writeTo)
            return file
        } catch (failure: Throwable) {
            file.delete()
            throw failure
        }
    }

    private fun sharePdf(pdf: File): List<Uri> = try {
        listOf(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdf))
    } catch (failure: Throwable) {
        pdf.delete()
        throw failure
    }

    // ── Header: logo + app name + title + customer name ───────────────────────
    private fun drawHeader(
        canvas: Canvas,
        customer: CustomerSummary,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface
    ): Int {
        val logoSize = 44f
        val logoX    = 40f
        val logoY    = startY.toFloat()

        drawRadafiqLogo(canvas, logoX, logoY, logoSize)

        // App name beside logo
        val appNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize  = 18f
            typeface  = bold
            color     = statementStyle.primary
        }
        val appSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize  = 9f
            typeface  = regular
            color     = statementStyle.mutedText
        }
        canvas.drawText("Radafiq", logoX + logoSize + 10f, logoY + 28f, appNamePaint)
        canvas.drawText("Customer Statement", logoX + logoSize + 10f, logoY + 42f, appSubPaint)

        // Divider line
        val linePaint = Paint().apply {
            strokeWidth = 1f
            color       = statementStyle.outline
        }
        val lineY = logoY + logoSize + 12f
        canvas.drawLine(40f, lineY, (pageWidth - 40).toFloat(), lineY, linePaint)

        // Customer name + date
        val customerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 22f
            typeface = statementStyle.headline
            color    = statementStyle.text
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 9f
            typeface = regular
            color    = statementStyle.mutedText
        }
        val generatedDate = LocalDateTime.now()
            .format(DateTimeFormatter.ofPattern("dd MMM yyyy"))

        canvas.drawText(customer.name, 40f, lineY + 22f, customerPaint)
        canvas.drawText("Statement generated on $generatedDate", 40f, lineY + 36f, datePaint)

        return (lineY + 50f).toInt()
    }

    // ── Radafiq logo: loads logo-Photoroom.png from assets ─────────────────
    private fun drawRadafiqLogo(canvas: Canvas, x: Float, y: Float, size: Float) {
        val bitmap = runCatching {
            context.assets.open("logo-Photoroom.png").use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull() ?: return

        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val scale = minOf((size - 8f) / bw, (size - 8f) / bh)
        val w = bw * scale
        val h = bh * scale
        val offsetX = (size - w) / 2f
        val offsetY = (size - h) / 2f
        val dst = RectF(x + offsetX, y + offsetY, x + offsetX + w, y + offsetY + h)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val tile = RectF(x, y, x + size, y + size)
        paint.color = Color.WHITE
        canvas.drawRoundRect(tile, 8f, 8f, paint)
        canvas.drawBitmap(bitmap, null, dst, paint)
        paint.color = statementStyle.outline
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(tile, 8f, 8f, paint)
    }

    // ── Summary: 3 metric boxes ───────────────────────────────────────────────
    private fun drawSummary(
        canvas: Canvas,
        totalAmount: Double,
        paidAmount: Double,
        balance: Double,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface
    ): Int {
        // FIX-11: "Customer Paid" should reflect actual payments (settled + partial),
        // not the manually-entered creditDueAmount field.
        val boxes = listOf(
            Triple("Total Used",    formatMoney(totalAmount),   statementStyle.primary),
            Triple("Customer Paid", formatMoney(paidAmount),    statementStyle.primary),
            Triple("Balance Due",   formatMoney(balance),       if (balance > 0) statementStyle.error else statementStyle.primary)
        )
        return drawMetricBoxRow(canvas, boxes, pageWidth, startY, regular, bold)
    }

    // ── Dues summary: paid vs unpaid transaction counts ───────────────────────
    private fun drawDuesSummary(
        canvas: Canvas,
        logicalGroups: List<List<CustomerTransaction>>,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface
    ): Int {
        val totalTxns = logicalGroups.size
        val settled = logicalGroups.count { group -> group.all { it.isSettled } }
        val partial = logicalGroups.count { group ->
            !group.all { it.isSettled } && group.any { it.isSettled || it.partialPaidAmount > 0 }
        }
        val unpaid = logicalGroups.count { group ->
            group.none { it.isSettled || it.partialPaidAmount > 0 }
        }

        val amtSettled = logicalGroups.filter { g -> g.all { it.isSettled } }.sumOf { g -> g.sumOf { it.amount } }
        val amtPartial = logicalGroups.filter { g -> !g.all { it.isSettled } && g.any { it.isSettled || it.partialPaidAmount > 0 } }
            .sumOf { g -> g.sumOf { it.outstanding } }
        val amtUnpaid = logicalGroups.filter { g -> g.none { it.isSettled || it.partialPaidAmount > 0 } }
            .sumOf { g -> g.sumOf { it.amount } }

        // Section header
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            typeface = bold
            color    = statementStyle.mutedText
        }
        canvas.drawText("DUES OVERVIEW", 40f, startY.toFloat(), headerPaint)

        val cardY    = startY + 8
        val cardH    = 62
        val gap      = 8
        val cardW    = (pageWidth - 80 - gap * 2) / 3

        data class DueBox(val label: String, val count: String, val amount: String, val color: Int)
        val dueBoxes = listOf(
            DueBox("Settled",       "$settled of $totalTxns", formatMoney(amtSettled), statementStyle.primary),
            DueBox("Partial Paid",  "$partial of $totalTxns", formatMoney(amtPartial), statementStyle.warning),
            DueBox("Unpaid",        "$unpaid of $totalTxns",  formatMoney(amtUnpaid),  statementStyle.error)
        )

        dueBoxes.forEachIndexed { i, box ->
            val left  = 40f + i * (cardW + gap)
            val right = left + cardW
            val top   = cardY.toFloat()
            val bot   = (cardY + cardH).toFloat()
            val radius = 10f

            // Card fill
            val fillPaint = Paint().apply { this.color = statementStyle.surface }
            canvas.drawRoundRect(RectF(left, top, right, bot), radius, radius, fillPaint)

            // Left accent bar — clip to card shape so it respects rounded corners
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = box.color }
            canvas.save()
            val clipPath = Path().apply {
                addRoundRect(RectF(left, top, right, bot), radius, radius, Path.Direction.CW)
            }
            canvas.clipPath(clipPath)
            canvas.drawRect(RectF(left, top, left + 5f, bot), accentPaint)
            canvas.restore()

            // Border
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style       = Paint.Style.STROKE
                strokeWidth = 1f
                this.color  = statementStyle.outline
            }
            canvas.drawRoundRect(RectF(left, top, right, bot), radius, radius, borderPaint)

            // Label
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize   = 8f
                typeface   = bold
                this.color = statementStyle.mutedText
            }
            canvas.drawText(box.label, left + 12f, top + 16f, labelPaint)

            // Count
            val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize   = 14f
                typeface   = bold
                this.color = box.color
            }
            canvas.drawText(box.count, left + 12f, top + 36f, countPaint)

            // Amount
            val amtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize   = 8f
                typeface   = bold
                this.color = statementStyle.mutedText
            }
            canvas.drawText(box.amount, left + 12f, top + 52f, amtPaint)
        }

        return cardY + cardH + 8
    }

    // ── Generic metric box row ────────────────────────────────────────────────
    private fun drawMetricBoxRow(
        canvas: Canvas,
        boxes: List<Triple<String, String, Int>>,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface
    ): Int {
        val gap    = 8
        val boxW   = (pageWidth - 80 - gap * (boxes.size - 1)) / boxes.size
        val boxH   = 52

        boxes.forEachIndexed { i, (label, value, color) ->
            val left  = 40f + i * (boxW + gap)
            val right = left + boxW
            val top   = startY.toFloat()
            val bot   = (startY + boxH).toFloat()

            val fillPaint = Paint().apply { this.color = statementStyle.surface }
            canvas.drawRoundRect(RectF(left, top, right, bot), 10f, 10f, fillPaint)

            val borderPaint = Paint().apply {
                style       = Paint.Style.STROKE
                strokeWidth = 1f
                this.color  = statementStyle.outline
            }
            canvas.drawRoundRect(RectF(left, top, right, bot), 10f, 10f, borderPaint)

            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize   = 8f
                typeface   = bold
                this.color = statementStyle.mutedText
            }
            canvas.drawText(label, left + 10f, top + 16f, labelPaint)

            val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize   = 13f
                typeface   = bold
                this.color = color
            }
            canvas.drawText(value, left + 10f, top + 38f, valuePaint)
        }

        return startY + boxH + 6
    }

    // ── Section header ────────────────────────────────────────────────────────
    private fun drawSectionHeader(
        canvas: Canvas,
        title: String,
        pageWidth: Int,
        startY: Int,
        bold: Typeface
    ): Int {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            typeface = bold
            color    = statementStyle.mutedText
        }
        canvas.drawText(title.uppercase(), 40f, startY.toFloat(), paint)

        val linePaint = Paint().apply {
            strokeWidth = 1f
            color       = statementStyle.outline
        }
        canvas.drawLine(40f, (startY + 5).toFloat(), (pageWidth - 40).toFloat(), (startY + 5).toFloat(), linePaint)

        return startY + 14
    }

    // ── Split transaction row ─────────────────────────────────────────────────
    private fun drawSplitTransactionRow(
        canvas: Canvas,
        row: StatementRow,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface
    ): Int {
        val splits = row.transactions
        val first = splits.first()
        val allSettled = splits.all { it.isSettled }
        val partiallyPaid = splits.any { it.isSettled || it.partialPaidAmount > 0 }
        val rowH = 38
        val left  = 40f
        val right = (pageWidth - 40).toFloat()

        val rowFill = Paint().apply { color = statementStyle.surface }
        canvas.drawRoundRect(RectF(left, startY.toFloat(), right, (startY + rowH).toFloat()), 8f, 8f, rowFill)

        val statusColor = when {
            allSettled -> statementStyle.primary
            partiallyPaid -> statementStyle.warning
            else -> statementStyle.error
        }
        val barPaint = Paint().apply { color = statementStyle.primary }
        canvas.drawRoundRect(RectF(left, startY.toFloat(), left + 4f, (startY + rowH).toFloat()), 4f, 4f, barPaint)

        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; typeface = bold; color = statementStyle.text }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; typeface = bold; color = statementStyle.mutedText }
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; typeface = bold; color = statementStyle.primary }
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; typeface = regular; color = statusColor }

        canvas.drawText(first.transactionDate, left + 10f, startY + 14f, labelPaint)
        canvas.drawText(fitText(first.name, right - left - 210f, namePaint), left + 80f, startY + 14f, namePaint)
        canvas.drawText(formatMoney(row.amount), right - 120f, startY + 14f, amountPaint)
        val splitStatus = when {
            allSettled -> "✓ Settled"
            partiallyPaid -> "~ Partial"
            else -> "✗ Unpaid"
        }
        canvas.drawText(splitStatus, left + 80f, startY + 28f, statusPaint)
        canvas.drawText("Balance ${formatMoney(row.runningBalance)}", right - 120f, startY + 28f, labelPaint)

        val sepPaint = Paint().apply { strokeWidth = 0.5f; color = statementStyle.outline }
        canvas.drawLine(left, (startY + rowH).toFloat(), right, (startY + rowH).toFloat(), sepPaint)

        return startY + rowH + 4
    }

    // ── Transaction row ───────────────────────────────────────────────────────
    private fun drawTransactionRow(
        canvas: Canvas,
        row: StatementRow,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface
    ): Int {
        val transaction = row.transactions.single()
        val rowH   = 38
        val left   = 40f
        val right  = (pageWidth - 40).toFloat()

        // Row background
        val rowFill = Paint().apply { color = statementStyle.surface }
        canvas.drawRoundRect(RectF(left, startY.toFloat(), right, (startY + rowH).toFloat()), 8f, 8f, rowFill)

        // Status color + left bar
        val statusColor = when {
            transaction.isSettled                          -> statementStyle.primary
            transaction.partialPaidAmount > 0              -> statementStyle.warning
            else                                           -> statementStyle.error
        }
        val barPaint = Paint().apply { color = statusColor }
        canvas.drawRoundRect(RectF(left, startY.toFloat(), left + 4f, (startY + rowH).toFloat()), 4f, 4f, barPaint)

        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8f
            typeface = bold
            color    = statementStyle.mutedText
        }
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f
            typeface = bold
            color    = statementStyle.text
        }
        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            typeface = bold
            color    = statementStyle.primary
        }
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8f
            typeface = regular
            color    = statusColor
        }

        val textTop = startY + 14f
        val textBot = startY + 28f

        canvas.drawText(transaction.transactionDate, left + 10f, textTop, datePaint)
        canvas.drawText(fitText(transaction.name, right - left - 210f, namePaint), left + 80f, textTop, namePaint)

        val statusText = when {
            transaction.isSettled                     -> "✓ Settled"
            transaction.partialPaidAmount > 0         -> "~ Partial ${formatMoney(transaction.partialPaidAmount)}"
            else                                      -> "✗ Unpaid"
        }
        canvas.drawText(formatMoney(transaction.amount), right - 120f, textTop, amountPaint)
        canvas.drawText(statusText, left + 80f, textBot, statusPaint)
        canvas.drawText("Balance ${formatMoney(row.runningBalance)}", right - 120f, textBot, datePaint)

        // Separator
        val sepPaint = Paint().apply {
            strokeWidth = 0.5f
            color       = statementStyle.outline
        }
        canvas.drawLine(left, (startY + rowH).toFloat(), right, (startY + rowH).toFloat(), sepPaint)

        return startY + rowH + 4
    }

    private fun drawEmiSchedule(
        firstCanvas: Canvas,
        emiTransactions: List<CustomerTransaction>,
        pageWidth: Int,
        pageHeight: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface,
        nextPage: () -> Canvas
    ): Int {
        var canvas = firstCanvas
        var yPos = startY
        var needsHeading = true
        val headerRowH = 32
        val rowH = 36
        val pageBottom = pageHeight - 44
        val sectionHeadingH = 18
        val maxRowsPerCard = (pageBottom - 40 - sectionHeadingH - headerRowH - 4) / (rowH + 2)
        val cards = emiTransactions.groupBy { it.emiGroupId }.values.flatMap { transactions ->
            val sorted = transactions.sortedBy { it.emiIndex }
            sorted.chunked(maxRowsPerCard).map { rows -> sorted to rows }
        }
        val cardLeft = 40f
        val cardRight = (pageWidth - 40).toFloat()

        for ((group, rows) in cards) {
            val first = group.first()
            val groupName = first.name.substringBefore(" — EMI").ifBlank { first.name }
            val groupHeight = headerRowH + rows.size * (rowH + 2) + 4
            if (yPos + groupHeight + (if (needsHeading) sectionHeadingH else 0) > pageBottom) {
                canvas = nextPage()
                yPos = 40
                needsHeading = true
            }
            if (needsHeading) {
                yPos = drawSectionHeader(canvas, "EMI Schedule", pageWidth, yPos, bold) + 4
                needsHeading = false
            }

            // Card background for EMI group
            val cardFill = Paint().apply { color = statementStyle.surface }
            val cardTop = yPos.toFloat()
            val cardBot = (yPos + groupHeight).toFloat()

            // Create card path for clipping accent bar to rounded corners
            val cardRadius = 10f
            val cardRect = RectF(cardLeft, cardTop, cardRight, cardBot)
            val cardPath = Path().apply {
                addRoundRect(cardRect, cardRadius, cardRadius, Path.Direction.CW)
            }

            // Fill card background
            canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardFill)

            // Left accent bar — clipped to card shape so corners don't bleed
            canvas.save()
            canvas.clipPath(cardPath)
            val barPaint = Paint().apply { color = statementStyle.secondary }
            canvas.drawRect(RectF(cardLeft, cardTop, cardLeft + 4f, cardBot), barPaint)
            canvas.restore()

            // Border
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = statementStyle.outline
            }
            canvas.drawRoundRect(cardRect, cardRadius, cardRadius, borderPaint)

            // Group header row — slightly darker background
            val headerBgPaint = Paint().apply { color = statementStyle.raisedSurface }
            canvas.drawRoundRect(
                RectF(cardLeft + 4f, cardTop, cardRight, cardTop + headerRowH),
                0f, 0f, headerBgPaint
            )

            val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 10f; typeface = bold; color = statementStyle.secondary
            }
            val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 9f; typeface = regular; color = statementStyle.mutedText
                textAlign = Paint.Align.RIGHT
            }
            val paidCount = group.count { it.isSettled }
            canvas.drawText(groupName, cardLeft + 14f, yPos + 20f, namePaint)
            canvas.drawText(
                "$paidCount/${group.size} paid",
                cardRight - 14f, yPos + 20f, countPaint
            )
            yPos += headerRowH

            // Separator after header
            val sepPaint = Paint().apply { strokeWidth = 0.5f; color = statementStyle.outline }
            canvas.drawLine(cardLeft + 4f, yPos.toFloat(), cardRight, yPos.toFloat(), sepPaint)

            // Installment rows
            val instDatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 8f; typeface = bold; color = statementStyle.mutedText
            }
            val instLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 9f; typeface = regular; color = statementStyle.text
            }
            val instAmountPaintRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 10f; typeface = bold; textAlign = Paint.Align.RIGHT
            }
            val instStatusPaintRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 8f; typeface = bold; textAlign = Paint.Align.RIGHT
            }

            for (tx in rows) {
                val statusColor = if (tx.isSettled) statementStyle.primary else statementStyle.warning
                instAmountPaintRight.color = statusColor
                instStatusPaintRight.color = statusColor

                // Status dot — vertically centered
                val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = statusColor }
                canvas.drawCircle(cardLeft + 14f, yPos + rowH / 2f, 3.5f, dot)

                val leftCol = cardLeft + 28f

                canvas.drawText(
                    "EMI ${tx.emiIndex + 1}/${tx.emiTotal}",
                    leftCol, yPos + 14f, instDatePaint
                )
                canvas.drawText(
                    tx.transactionDate,
                    leftCol, yPos + 28f, instLabelPaint
                )

                // Amount + status — right-aligned from same edge
                val rightEdge = cardRight - 14f
                canvas.drawText(
                    formatMoney(tx.amount),
                    rightEdge, yPos + 14f, instAmountPaintRight
                )
                // Same status label length: pad with leading space so alignment matches
                val statusLabel = if (tx.isSettled) "Paid ✓" else "Pending"
                canvas.drawText(statusLabel, rightEdge, yPos + 28f, instStatusPaintRight)

                // Row separator
                canvas.drawLine(
                    cardLeft + 12f, (yPos + rowH).toFloat(),
                    cardRight - 4f, (yPos + rowH).toFloat(), sepPaint
                )
                yPos += rowH + 2
            }
            yPos += 8
        }

        return yPos
    }

    // ── Footer ────────────────────────────────────────────────────────────────
    private fun drawFooter(
        canvas: Canvas,
        pageNumber: Int,
        pageHeight: Int,
        generatedByName: String,
        regular: Typeface
    ) {
        // Footer divider
        val linePaint = Paint().apply {
            strokeWidth = 0.8f
            color       = statementStyle.outline
        }
        canvas.drawLine(40f, (pageHeight - 44).toFloat(), 555f, (pageHeight - 44).toFloat(), linePaint)

        val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8f
            typeface = regular
            color    = statementStyle.primary
        }
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8f
            typeface = regular
            color    = statementStyle.mutedText
        }

        val timestamp = LocalDateTime.now()
            .format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm"))

        // Left: generated by actual user name
        canvas.drawText("Generated by: $generatedByName", 40f, (pageHeight - 28).toFloat(), leftPaint)

        // Center: timestamp
        canvas.drawText("Generated: $timestamp", 40f, (pageHeight - 16).toFloat(), rightPaint)

        // Right: page + branding
        canvas.drawText("Page $pageNumber  •  Radafiq", 430f, (pageHeight - 16).toFloat(), rightPaint)
    }

    private fun drawSettlementHistoryRow(
        canvas: Canvas,
        entry: CustomerSettlementEntry,
        pageWidth: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface,
        rowFillPaint: Paint,
        datePaint: Paint,
        namePaint: Paint,
        labelPaint: Paint,
        sepPaint: Paint
    ): Int {
        val rowH   = 38
        val left   = 40f
        val right  = (pageWidth - 40).toFloat()

        val entryColor = when (entry.type) {
            "settled" -> statementStyle.primary
            "partial" -> statementStyle.warning
            else -> statementStyle.error
        }

        canvas.drawRoundRect(RectF(left, startY.toFloat(), right, (startY + rowH).toFloat()), 8f, 8f, rowFillPaint)

        val barPaint = Paint().apply { color = entryColor }
        canvas.drawRoundRect(RectF(left, startY.toFloat(), left + 4f, (startY + rowH).toFloat()), 4f, 4f, barPaint)

        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; typeface = bold; color = entryColor }

        val textTop = startY + 14f
        val textBot = startY + 28f

        canvas.drawText(entry.date, left + 10f, textTop, datePaint)
        canvas.drawText(entry.transactionName, left + 80f, textTop, namePaint)
        canvas.drawText(entry.label, left + 80f, textBot, labelPaint)
        canvas.drawText(formatMoney(entry.amount), right - 120f, textTop, amountPaint)

        canvas.drawLine(left, (startY + rowH).toFloat(), right, (startY + rowH).toFloat(), sepPaint)

        return startY + rowH + 4
    }

    private fun drawSavingsSection(
        firstCanvas: Canvas,
        entries: List<SavingsEntry>,
        pageWidth: Int,
        pageHeight: Int,
        startY: Int,
        regular: Typeface,
        bold: Typeface,
        nextPage: () -> Canvas
    ) {
        var canvas = firstCanvas
        var yPos = drawSectionHeader(canvas, "Savings Details", pageWidth, startY, bold)
        yPos += 8

        val sorted = entries.sortedByDescending { it.date }
        val totalDeposits = sorted.filter { it.type == com.radafiq.data.models.SavingsType.DEPOSIT }.sumOf { it.amount }
        val totalWithdrawals = sorted.filter { it.type == com.radafiq.data.models.SavingsType.WITHDRAWAL }.sumOf { it.amount }
        val netSavings = totalDeposits - totalWithdrawals

        val boxes = listOf(
            Triple("Total Deposits",  formatMoney(totalDeposits),   statementStyle.primary),
            Triple("Total Withdrawn", formatMoney(totalWithdrawals), statementStyle.warning),
            Triple("Net Savings",     formatMoney(netSavings),      if (netSavings >= 0) statementStyle.primary else statementStyle.error)
        )
        yPos = drawMetricBoxRow(canvas, boxes, pageWidth, yPos, regular, bold)
        yPos += 10

        // Hoisted paints — same properties for all entries, created once
        val rowFillPaint = Paint().apply { color = statementStyle.surface }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; typeface = bold; color = statementStyle.mutedText }
        val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; typeface = bold; color = statementStyle.text }
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; typeface = regular; color = statementStyle.mutedText }
        val sepPaint = Paint().apply { strokeWidth = 0.5f; color = statementStyle.outline }

        for (entry in sorted) {
            if (yPos > pageHeight - 90) {
                canvas = nextPage()
                yPos = drawSectionHeader(canvas, "Savings Details (continued)", pageWidth, 40, bold) + 8
            }
            val rowH   = 38
            val left   = 40f
            val right  = (pageWidth - 40).toFloat()

            val isDeposit = entry.type == com.radafiq.data.models.SavingsType.DEPOSIT
            val entryColor = if (isDeposit) statementStyle.primary else statementStyle.error

            canvas.drawRoundRect(RectF(left, yPos.toFloat(), right, (yPos + rowH).toFloat()), 8f, 8f, rowFillPaint)

            val barPaint = Paint().apply { color = entryColor }
            canvas.drawRoundRect(RectF(left, yPos.toFloat(), left + 4f, (yPos + rowH).toFloat()), 4f, 4f, barPaint)

            val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; typeface = bold; color = entryColor }

            val label = if (isDeposit) "Deposit" else "Withdrawal"
            canvas.drawText(entry.date, left + 10f, yPos + 14f, datePaint)
            canvas.drawText(label, left + 80f, yPos + 14f, namePaint)
            if (entry.note.isNotBlank()) {
                canvas.drawText(entry.note, left + 80f, yPos + 28f, notePaint)
            }
            canvas.drawText(formatMoney(entry.amount), right - 120f, yPos + 14f, amountPaint)

            canvas.drawLine(left, (yPos + rowH).toFloat(), right, (yPos + rowH).toFloat(), sepPaint)

            yPos += rowH + 4
        }

    }

    private fun wrapText(text: String, width: Float, paint: Paint): List<String> = buildList {
        val line = text.replace(Regex("\\s+"), " ").trim()
        var start = 0
        while (start < line.length) {
            val count = paint.breakText(line, start, line.length, true, width, null)
            var end = start + count.coerceAtLeast(1)
            if (end < line.length) {
                val space = line.lastIndexOf(' ', end)
                if (space > start) end = space
                if (line[end - 1].isHighSurrogate()) end--
            }
            add(line.substring(start, end))
            start = if (line.getOrNull(end) == ' ') end + 1 else end
        }
    }

    private fun fitText(text: String, width: Float, paint: Paint): String {
        val singleLine = text.replace(Regex("\\s+"), " ").trim()
        if (paint.measureText(singleLine) <= width) return singleLine
        val count = paint.breakText(singleLine, true, width - paint.measureText("…"), null)
        val end = if (count > 0 && Character.isHighSurrogate(singleLine[count - 1])) count - 1 else count
        return singleLine.take(end) + "…"
    }

    private fun formatMoney(amount: Double): String {
        val formatter = java.text.NumberFormat.getNumberInstance(java.util.Locale("en", "IN"))
        formatter.minimumFractionDigits = 2
        formatter.maximumFractionDigits = 2
        return "₹${formatter.format(amount)}"
    }
}
