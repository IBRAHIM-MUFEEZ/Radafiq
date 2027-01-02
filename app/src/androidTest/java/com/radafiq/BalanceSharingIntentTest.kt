package com.radafiq

import android.content.Intent
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.radafiq.ui.balanceShareChooser
import com.radafiq.ui.balanceShareMessage
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BalanceSharingIntentTest {
    @Test
    fun chooserOffersExactlyThePreviewAsPlainText() {
        val preview = balanceShareMessage("Asha Rao", 6649.5, LocalDate.of(2026, 1, 11))
        val chooser = balanceShareChooser(preview)

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val payload = requireNotNull(IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, payload.action)
        assertEquals("text/plain", payload.type)
        assertEquals(preview, payload.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(setOf(Intent.EXTRA_TEXT), payload.extras?.keySet())
        assertNull(payload.component)
        assertNull(payload.`package`)
        assertNull(payload.clipData)
        assertNull(payload.data)
    }
}
