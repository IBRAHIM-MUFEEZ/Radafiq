package com.radafiq

import com.radafiq.reminders.reminderDays
import com.radafiq.ui.evaluateAmountExpression
import com.radafiq.ui.trimAmount
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerRegressionTest {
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
