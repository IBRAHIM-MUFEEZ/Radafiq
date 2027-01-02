package com.radafiq

import com.radafiq.ui.balanceShareMessage
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BalanceSharingTest {
    private val date = LocalDate.of(2026, 1, 11)

    @Test
    fun messageContainsTheCustomerCurrentBalanceAndDate() {
        assertEquals(
            "Asha Rao\nCurrent balance ₹6,649.50\nAs of 11/01/2026",
            balanceShareMessage("Asha Rao", 6649.5, date)
        )
    }

    @Test
    fun messagePreservesZeroAndCreditBalances() {
        assertEquals(
            "Asha Rao\nCurrent balance ₹0.00\nAs of 11/01/2026",
            balanceShareMessage("Asha Rao", 0.0, date)
        )
        assertEquals(
            "Asha Rao\nCurrent balance ₹-120.00\nAs of 11/01/2026",
            balanceShareMessage("Asha Rao", -120.0, date)
        )
    }
}
