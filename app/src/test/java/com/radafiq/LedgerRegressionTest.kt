package com.radafiq

import com.radafiq.data.backup.statementRows
import com.radafiq.data.models.AccountKind
import com.radafiq.data.models.CustomerTransaction
import com.radafiq.reminders.reminderDays
import com.radafiq.ui.evaluateAmountExpression
import com.radafiq.ui.trimAmount
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerRegressionTest {
    @Test
    fun statementBalancesAccumulateSameDayChargesInEntryOrder() {
        val first = statementTransaction("first", 7000.0, Instant.parse("2026-12-24T03:00:11Z"))
        val second = statementTransaction("second", 2000.0, Instant.parse("2026-12-24T03:00:12Z"))

        val rows = statementRows(listOf(second, first, second), includeSettled = true)

        assertEquals(listOf("first", "second"), rows.map { it.transactions.single().id })
        assertEquals(listOf(7000.0, 9000.0), rows.map { it.runningBalance })
    }

    @Test
    fun statementGroupsSplitChargesAndAppliesPaymentsOnce() {
        val first = statementTransaction("first", 2000.0).copy(isSettled = true, partialPaidAmount = 400.0)
        val settledSplit = statementTransaction("split-1", 3000.0).copy(splitGroupId = "split", isSettled = true)
        val dueSplit = statementTransaction("split-2", 4000.0).copy(splitGroupId = "split", partialPaidAmount = 600.0)
        val transactions = listOf(first, settledSplit, dueSplit)

        val all = statementRows(transactions, includeSettled = true)
        assertEquals(listOf(0.0, 3400.0), all.map { it.runningBalance })
        val open = statementRows(transactions, includeSettled = false).single()
        assertEquals(7000.0, open.amount, 0.0)
        assertEquals(3400.0, open.runningBalance, 0.0)
    }

    private fun statementTransaction(id: String, amount: Double, createdAt: Instant? = null) =
        CustomerTransaction(
            id = id, customerId = "customer", name = id, accountId = "card",
            accountName = "Card", accountKind = AccountKind.CREDIT_CARD, amount = amount,
            _transactionDate = "2026-12-24", createdAt = createdAt
        )

    @Test
    fun calculatorCanReuseLargeDecimalResult() {
        val result = requireNotNull(evaluateAmountExpression("1000000000 / 3").value)
        val rendered = trimAmount(result)
        assertFalse(rendered.contains('E'))
        assertEquals(result, requireNotNull(evaluateAmountExpression(rendered).value), 0.0)
    }

    @Test
    fun duplicatePlusHasAnErrorAndNoAmount() {
        val result = evaluateAmountExpression("12+3++")
        assertNull(result.value)
        assertTrue(result.error.orEmpty().contains("single +"))
    }

    @Test
    fun reminderWindowEndsOnDueDateEvenForDistantDueDates() {
        val due = LocalDate.of(2027, 4, 24)
        val dates = reminderDays(due, due.minusMonths(2))
        assertEquals(6, dates.size)
        assertEquals(due.minusDays(5), dates.first())
        assertEquals(due, dates.last())
        assertEquals(listOf(due), reminderDays(due, due))
        assertTrue(reminderDays(due, due.plusDays(1)).isEmpty())
    }
}
