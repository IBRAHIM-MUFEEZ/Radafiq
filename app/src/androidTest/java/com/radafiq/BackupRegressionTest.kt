package com.radafiq

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.Timestamp
import com.radafiq.data.backup.BackupJsonSerializer
import com.radafiq.data.models.BackupRecord
import com.radafiq.data.models.BackupTransactionHistory
import com.radafiq.data.models.FirestoreBackupPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRegressionTest {
    @Test
    fun preservesSavingsAccountAndHistoryTimestamp() {
        val timestamp = Timestamp(1_735_689_600L, 123_456_789)
        val payload = FirestoreBackupPayload(
            exportedAt = "2025-01-02T00:00:00Z",
            transactions = listOf(BackupRecord("charge", mapOf("amount" to 100.5))),
            savings = listOf(BackupRecord("saving", mapOf("bankAccountId" to "bank-01"))),
            transactionHistory = listOf(
                BackupTransactionHistory(
                    transactionId = "charge",
                    settlements = listOf(BackupRecord("partial", mapOf("timestamp" to timestamp))),
                    transfers = listOf(BackupRecord("transfer", mapOf("transactionIds" to listOf("charge"))))
                )
            )
        )
        assertEquals(payload, BackupJsonSerializer.fromJson(BackupJsonSerializer.toJson(payload)))
    }

    @Test
    fun rejectsUnrelatedUnsupportedAndDuplicateRecordBackups() {
        val valid = """{"version":1,"customers":[],"accounts":[],"transactions":[],"payments":[],"savings":[]}"""
        assertTrue(BackupJsonSerializer.fromJson(valid).transactions.isEmpty())
        assertTrue(runCatching { BackupJsonSerializer.fromJson("{}") }.isFailure)
        assertTrue(runCatching { BackupJsonSerializer.fromJson(valid.replace("version\":1", "version\":2")) }.isFailure)
        val duplicate = valid.replace(
            "\"customers\":[]",
            """"customers":[{"id":"duplicate","fields":{}},{"id":"duplicate","fields":{}}]"""
        )
        assertTrue(runCatching { BackupJsonSerializer.fromJson(duplicate) }.isFailure)
    }
}
