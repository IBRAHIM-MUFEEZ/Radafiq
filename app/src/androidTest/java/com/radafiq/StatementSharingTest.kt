package com.radafiq

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.radafiq.data.backup.StatementFormat
import com.radafiq.data.backup.StatementGenerator
import com.radafiq.data.backup.StatementImageViewport
import com.radafiq.data.backup.StatementStyle
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.CustomerSummary
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.data.models.LedgerAction
import com.radafiq.data.models.LedgerActivity
import com.radafiq.data.models.LedgerChange
import com.radafiq.data.models.SavingsEntry
import com.radafiq.data.models.SavingsType
import com.radafiq.ui.statementShareIntent
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatementSharingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun activityLogExportsAllPagesAsOneShareablePdf() = runBlocking {
        val entries = (1..13).map {
            LedgerActivity(
                id = "$it", action = LedgerAction.TRANSACTION_EDITED, customerName = "Meera",
                transactionName = "Purchase $it", amount = 125.0, transactionCount = 1,
                occurredAt = Instant.parse("2026-12-24T06:31:15Z"),
                changes = listOf(LedgerChange("Amount", "₹125.00", "₹145.00"))
            )
        }
        val pages = generator(Color.BLACK, Color.WHITE).generateActivityLog(entries, ZoneOffset.UTC).getOrThrow()
        val uri = pages.single()
        try {
            val intent = statementShareIntent(StatementFormat.PDF, pages)
            assertEquals("application/pdf", intent.type)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            val descriptor = requireNotNull(context.contentResolver.openFileDescriptor(uri, "r"))
            PdfRenderer(descriptor).use { assertEquals(2, it.pageCount) }
            saveFixture(uri, "activity-edit.pdf")
        } finally {
            deleteExport(uri)
        }
    }

    @Test
    fun sharesOneLosslessLightPageThroughTheAndroidSharesheet() {
        runBlocking {
            val pages = generator(Color.WHITE, Color.BLACK).generateStatement(
                customer = customer(),
                format = StatementFormat.PNG
            ).getOrThrow()

            try {
                val page = pages.single()
                val intent = statementShareIntent(StatementFormat.PNG, pages)
                assertEquals(Intent.ACTION_SEND, intent.action)
                assertEquals(page, IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                assertReadGrant(intent, pages)
                assertImage(page, Color.WHITE)
                saveFixture(page, "statement-light.png")
            } finally {
                pages.forEach(::deleteExport)
            }
        }
    }

    @Test
    fun sharesEveryDarkScreenInOrderIncludingLongEmiAndSavingsSections() {
        runBlocking {
            val generator = generator(Color.BLACK, Color.WHITE)
            val customer = customer(includeLongSections = true)
            val pdf = generator.generateStatement(customer).getOrThrow().single()
            try {
                val images = generator.generateStatement(customer, format = StatementFormat.PNG).getOrThrow()
                try {
                    assertTrue(images.size >= 4)
                    assertEquals("application/pdf", context.contentResolver.getType(pdf))
                    assertEquals(
                        Intent.ACTION_SEND,
                        statementShareIntent(StatementFormat.PDF, listOf(pdf)).action
                    )
                    val intent = statementShareIntent(StatementFormat.PNG, images)
                    assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
                    assertEquals(
                        images,
                        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    )
                    assertReadGrant(intent, images)
                    images.forEachIndexed { index, image ->
                        val number = (index + 1).toString().padStart(3, '0')
                        assertTrue(image.lastPathSegment.orEmpty().endsWith("_page-$number.png"))
                        assertEquals("image/png", context.contentResolver.getType(image))
                    }
                    assertImage(images.first(), Color.BLACK)
                    assertImage(images.last(), Color.BLACK)
                    saveFixture(images.first(), "statement-dark.png")
                } finally {
                    images.forEach(::deleteExport)
                }
            } finally {
                deleteExport(pdf)
            }
        }
    }

    private fun assertReadGrant(intent: Intent, pages: List<Uri>) {
        assertEquals("image/png", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val clip = requireNotNull(intent.clipData)
        assertEquals(pages, List(clip.itemCount) { clip.getItemAt(it).uri })
    }

    private fun assertImage(uri: Uri, background: Int) {
        assertEquals("image/png", context.contentResolver.getType(uri))
        val image = requireNotNull(context.contentResolver.openInputStream(uri)).use {
            requireNotNull(BitmapFactory.decodeStream(it))
        }
        try {
            val viewport = StatementImageViewport.from(context)
            assertEquals(viewport.width, image.width)
            assertEquals(viewport.height, image.height)
            assertEquals(background, image.getPixel(15, 15))
            val hasContent = (16 until image.height - 16 step 6).any { y ->
                (16 until image.width - 16 step 6).any { x -> image.getPixel(x, y) != background }
            }
            assertTrue(hasContent)
        } finally {
            image.recycle()
        }
    }

    private fun deleteExport(uri: Uri) {
        context.contentResolver.delete(uri, null, null)
    }

    private fun saveFixture(uri: Uri, name: String) {
        if (InstrumentationRegistry.getArguments().getString("saveStatementFixtures") != "true") return
        val file = java.io.File(context.cacheDir, name)
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
    }

    private fun generator(background: Int, foreground: Int) = StatementGenerator(
        context,
        StatementStyle(
            background = background,
            surface = background,
            raisedSurface = background,
            text = foreground,
            mutedText = foreground,
            outline = foreground,
            primary = foreground,
            secondary = foreground,
            warning = foreground,
            error = foreground,
            body = Typeface.DEFAULT,
            emphasis = Typeface.DEFAULT_BOLD,
            headline = Typeface.DEFAULT
        )
    )

    private fun customer(includeLongSections: Boolean = false): CustomerSummary {
        val installments = if (includeLongSections) {
            (0 until 26).map { index ->
                CustomerTransaction(
                    id = "installment-$index",
                    customerId = "fixture",
                    name = "Sample installment",
                    accountId = "card",
                    accountName = "Card",
                    accountKind = AccountKind.CREDIT_CARD,
                    amount = 100.0,
                    _transactionDate = "2026-01-10",
                    emiGroupId = "fixture-installments",
                    emiIndex = index,
                    emiTotal = 26
                )
            }
        } else listOf(7000.0, 2000.0).mapIndexed { index, amount ->
            CustomerTransaction(
                id = "purchase-$index",
                customerId = "fixture",
                name = if (index == 0) "Office supplies" else "Delivery charge",
                accountId = "card",
                accountName = "Credit card",
                accountKind = AccountKind.CREDIT_CARD,
                amount = amount,
                _transactionDate = "2026-01-10"
            )
        }
        val savings = if (includeLongSections) {
            (1..30).map { index ->
                SavingsEntry(
                    id = "saving-$index",
                    customerId = "fixture",
                    customerName = "Statement Fixture",
                    amount = 10.0,
                    type = SavingsType.DEPOSIT,
                    date = "2026-01-10"
                )
            }
        } else emptyList()
        return CustomerSummary(
            id = "fixture",
            name = "Statement Fixture",
            totalAmount = installments.sumOf { it.amount },
            creditDueAmount = 0.0,
            manualPaidAmount = 0.0,
            settledTransactionAmount = 0.0,
            partialPaidAmount = 0.0,
            balance = installments.sumOf { it.amount },
            transactions = installments,
            savingsEntries = savings
        )
    }
}
