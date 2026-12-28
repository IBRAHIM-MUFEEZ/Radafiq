package com.radafiq

import com.radafiq.data.backup.DriveBackupRepository
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveUploadTest {
    @Test
    fun createAndUpdateStreamTheExactUtf8Backup() {
        val payload = """{"note":"₹50 · fixture"}"""
        for (create in listOf(true, false)) {
            val calls = mutableListOf<FixtureConnection>()
            val repository = DriveBackupRepository { url ->
                FixtureConnection(url, if (create) """{"files":[]}""" else """{"files":[{"id":"fixture"}]}""")
                    .also { calls.add(it) }
            }
            repository.uploadBackup("fixture-token", payload).getOrThrow()
            assertEquals(2, calls.size)
            val upload = calls.last()
            assertEquals(if (create) "POST" else "PATCH", upload.getRequestProperty("X-HTTP-Method-Override") ?: upload.requestMethod)
            assertEquals(upload.body.size().toLong(), upload.declaredLength)
            val multipart = upload.body.toString("UTF-8")
            assertEquals(create, multipart.contains("appDataFolder"))
            assertTrue(multipart.endsWith("\r\n\r\n$payload\r\n--Radafiq-boundary--"))
        }
    }

    private class FixtureConnection(url: URL, private val reply: String) : HttpURLConnection(url) {
        val body = ByteArrayOutputStream()
        private val headers = mutableMapOf<String, String>()
        val declaredLength get() = fixedContentLengthLong
        override fun setRequestProperty(key: String, value: String) { headers[key] = value }
        override fun getRequestProperty(key: String) = headers[key]
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = HTTP_OK
        override fun getInputStream() = reply.byteInputStream()
        override fun getOutputStream() = body
    }
}
