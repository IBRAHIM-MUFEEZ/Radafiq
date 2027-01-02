package com.radafiq.data.security

import androidx.annotation.Keep

@Keep
internal object OfflinePinKdf {
    private val available by lazy {
        try {
            System.loadLibrary("radafiq_pin")
            true
        } catch (_: LinkageError) {
            false
        }
    }

    fun derive(pin: String, salt: ByteArray, outputBytes: Int): ByteArray? {
        if (!available) return null
        val password = pin.toByteArray(Charsets.US_ASCII)
        return try {
            deriveNative(password, salt, outputBytes)
        } catch (_: LinkageError) {
            null
        } finally {
            password.fill(0)
        }
    }

    @JvmStatic
    private external fun deriveNative(pin: ByteArray, salt: ByteArray, outputBytes: Int): ByteArray?
}
