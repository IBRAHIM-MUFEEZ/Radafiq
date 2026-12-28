package com.radafiq.data.backup

import com.google.firebase.Timestamp
import com.radafiq.data.models.BackupRecord
import com.radafiq.data.models.BackupTransactionHistory
import com.radafiq.data.models.FirestoreBackupPayload
import com.radafiq.data.security.EncryptedSecurityBackup
import java.io.ByteArrayOutputStream
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

object BackupJsonSerializer {
    internal const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
    private const val SCHEMA_VERSION = 1
    private const val TIMESTAMP_KEY = "__radafiq_timestamp"

    internal fun readBackup(stream: InputStream): String = stream.use { input ->
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val bytesRead = input.read(buffer)
            if (bytesRead < 0) break
            total += bytesRead
            require(total <= MAX_BACKUP_BYTES) { "Backup file is too large (max 50 MB)." }
            result.write(buffer, 0, bytesRead)
        }
        result.toString(Charsets.UTF_8.name())
    }

    fun toJson(payload: FirestoreBackupPayload): String = encode(payload, null)

    internal fun toDriveJson(payload: FirestoreBackupPayload, security: EncryptedSecurityBackup?): String =
        encode(payload, security)

    internal fun readDriveSecurity(json: String): EncryptedSecurityBackup? {
        val section = JSONObject(json).optJSONObject("androidSecurity") ?: return null
        return EncryptedSecurityBackup(
            section.getString("revision"), section.getString("nonce"), section.getString("ciphertext")
        )
    }

    private fun encode(payload: FirestoreBackupPayload, security: EncryptedSecurityBackup?): String {
        return JSONObject().apply {
            put("version", payload.version)
            put("exportedAt", payload.exportedAt)
            put("profile", mapToJson(payload.profile))
            put("settings", mapToJson(payload.settings))
            put("customers", recordsToJson(payload.customers))
            put("accounts", recordsToJson(payload.accounts))
            put("transactions", recordsToJson(payload.transactions))
            put("payments", recordsToJson(payload.payments))
            put("savings", recordsToJson(payload.savings))
            put("activityLog", recordsToJson(payload.activityLog))
            if (security != null) put("androidSecurity", JSONObject()
                .put("revision", security.revision)
                .put("nonce", security.nonce)
                .put("ciphertext", security.ciphertext))
            if (payload.transactionHistory.isNotEmpty()) {
                put("transactionHistory", JSONArray().apply {
                    payload.transactionHistory.forEach { history ->
                        put(JSONObject().apply {
                            put("transactionId", history.transactionId)
                            put("settlements", recordsToJson(history.settlements))
                            put("transfers", recordsToJson(history.transfers))
                        })
                    }
                })
            }
        }.toString()
    }

    fun fromJson(json: String): FirestoreBackupPayload {
        require(json.length <= MAX_BACKUP_BYTES) { "Backup file is too large (max 50 MB)." }
        val root = JSONObject(json)
        require(root.opt("version") == SCHEMA_VERSION) { "This is not a supported Radafiq backup." }
        require(listOf("customers", "accounts", "transactions", "payments", "savings").all {
            root.opt(it) is JSONArray
        }) { "The backup is missing ledger records." }
        require(listOf("profile", "settings").all { !root.has(it) || root.opt(it) is JSONObject }) {
            "The backup contains invalid profile or settings data."
        }
        val transactions = jsonToRecords(root.getJSONArray("transactions"))
        val transactionIds = transactions.mapTo(hashSetOf()) { it.id }
        val historyIds = hashSetOf<String>()
        val history = if (root.has("transactionHistory")) {
            val entries = root.getJSONArray("transactionHistory")
            List(entries.length()) { index ->
                val entry = entries.getJSONObject(index)
                val id = entry.getString("transactionId")
                require(id in transactionIds && historyIds.add(id)) { "The backup contains invalid transaction history." }
                BackupTransactionHistory(
                    transactionId = id,
                    settlements = jsonToRecords(entry.getJSONArray("settlements")),
                    transfers = jsonToRecords(entry.getJSONArray("transfers"))
                )
            }
        } else emptyList()
        return FirestoreBackupPayload(
            version = SCHEMA_VERSION,
            exportedAt = root.optString("exportedAt"),
            profile = jsonToMap(root.optJSONObject("profile")),
            settings = jsonToMap(root.optJSONObject("settings")),
            customers = jsonToRecords(root.optJSONArray("customers")),
            accounts = jsonToRecords(root.optJSONArray("accounts")),
            transactions = transactions,
            payments = jsonToRecords(root.optJSONArray("payments")),
            savings = jsonToRecords(root.optJSONArray("savings")),
            transactionHistory = history,
            activityLog = if (root.has("activityLog")) jsonToRecords(root.getJSONArray("activityLog")) else emptyList()
        )
    }

    private fun recordsToJson(records: List<BackupRecord>): JSONArray {
        return JSONArray().apply {
            records.forEach { record ->
                put(
                    JSONObject().apply {
                        put("id", record.id)
                        put("fields", mapToJson(record.fields))
                    }
                )
            }
        }
    }

    private fun jsonToRecords(array: JSONArray?): List<BackupRecord> {
        if (array == null) return emptyList()
        val ids = hashSetOf<String>()
        return List(array.length()) { index ->
            val record = array.getJSONObject(index)
            val id = record.opt("id") as? String ?: ""
            require(id.isNotBlank() && '/' !in id && id != "." && id != ".." &&
                id.toByteArray(Charsets.UTF_8).size <= 1_500 && ids.add(id)
            ) { "The backup contains a missing, invalid, or repeated record ID." }
            BackupRecord(id = id, fields = jsonToMap(record.getJSONObject("fields")))
        }
    }

    private fun mapToJson(map: Map<String, Any?>): JSONObject {
        return JSONObject().apply {
            map.forEach { (key, value) ->
                put(key, anyToJsonValue(value))
            }
        }
    }

    private fun jsonToMap(jsonObject: JSONObject?): Map<String, Any?> {
        if (jsonObject == null) return emptyMap()
        val result = linkedMapOf<String, Any?>()
        val keys = jsonObject.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = jsonToAnyValue(jsonObject.get(key))
        }
        return result
    }

    private fun anyToJsonValue(value: Any?): Any? {
        return when (value) {
            null -> JSONObject.NULL
            is Timestamp -> JSONObject().put(TIMESTAMP_KEY, JSONArray().put(value.seconds).put(value.nanoseconds))
            is Map<*, *> -> mapToJson(value.entries.associate { it.key.toString() to it.value })
            is Iterable<*> -> JSONArray().apply {
                value.forEach { put(anyToJsonValue(it)) }
            }
            else -> value
        }
    }

    private fun jsonToAnyValue(value: Any?): Any? {
        return when (value) {
            JSONObject.NULL -> null
            is Int -> value.toLong()
            is JSONObject -> {
                val timestamp = if (value.length() == 1) value.optJSONArray(TIMESTAMP_KEY) else null
                if (timestamp?.length() == 2) Timestamp(timestamp.getLong(0), timestamp.getInt(1))
                else jsonToMap(value)
            }
            is JSONArray -> buildList {
                for (index in 0 until value.length()) {
                    add(jsonToAnyValue(value.get(index)))
                }
            }
            else -> value
        }
    }
}
