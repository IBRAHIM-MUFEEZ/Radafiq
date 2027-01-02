package com.radafiq.data.security

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import java.security.SecureRandom
import android.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.callbackFlow

internal data class EncryptedSecurityBackup(
    val revision: String,
    val nonce: String,
    val ciphertext: String
)

internal object SecurityBackupCipher {
    private const val BASE64_FLAGS = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    private fun encode(value: ByteArray) = Base64.encodeToString(value, BASE64_FLAGS)
    private fun decode(value: String) = Base64.decode(value, BASE64_FLAGS)

    fun generateKey(): String = encode(ByteArray(32).also(SecureRandom()::nextBytes))

    fun encrypt(uid: String, key: String, payload: String): EncryptedSecurityBackup {
        val revision = UUID.randomUUID().toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(key))
        cipher.updateAAD(associatedData(uid, revision))
        return EncryptedSecurityBackup(
            revision, encode(cipher.iv),
            encode(cipher.doFinal(payload.toByteArray(Charsets.UTF_8)))
        )
    }

    fun decrypt(uid: String, key: String, backup: EncryptedSecurityBackup): String {
        require(backup.nonce.length <= 32 && backup.ciphertext.length <= 8_192)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(key), GCMParameterSpec(128, decode(backup.nonce)))
        cipher.updateAAD(associatedData(uid, backup.revision))
        return cipher.doFinal(decode(backup.ciphertext)).toString(Charsets.UTF_8)
    }

    private fun associatedData(uid: String, revision: String): ByteArray =
        "radafiq-android-security-v1/$uid/$revision".toByteArray(Charsets.UTF_8)

    private fun secretKey(value: String): SecretKeySpec {
        val trimmed = value.trim()
        require(trimmed.length == 43)
        val key = decode(trimmed)
        require(key.size == 32 && encode(key) == trimmed)
        return SecretKeySpec(key, "AES")
    }
}

internal class SecurityBackupStore(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    fun isCurrentAccount(uid: String?) = uid != null && auth.currentUser?.uid == uid

    fun requireAccount(uid: String) {
        check(isCurrentAccount(uid)) { "The signed-in account changed." }
    }

    fun requirePrivateAnswer(uid: String, pin: String, answer: String) {
        requireAccount(uid)
        val normalized = normalizeRecoveryAnswer(answer)
        if (normalized == pin || normalized.equals(auth.currentUser?.email, ignoreCase = true)) {
            throw SecurityFlowException("Choose a private recovery answer different from your PIN or Google email.")
        }
    }

    suspend fun load(uid: String): EncryptedSecurityBackup? {
        requireAccount(uid)
        val document = backupDocument(uid).get(Source.SERVER).await()
        requireAccount(uid)
        if (!document.exists()) return null
        return EncryptedSecurityBackup(
            checkNotNull(document.getString("revision")),
            checkNotNull(document.getString("nonce")),
            checkNotNull(document.getString("ciphertext"))
        )
    }

    fun confirmedRevisions(uid: String) = callbackFlow<String?> {
        requireAccount(uid)
        val registration = backupDocument(uid).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) close(error)
            else if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                val revision = snapshot.get("revision") as? String
                if (snapshot.exists() && revision.isNullOrBlank()) {
                    close(SecurityFlowException("The account security backup could not be read."))
                } else {
                    trySend(revision)
                }
            }
        }
        awaitClose { registration.remove() }
    }.buffer(Channel.CONFLATED).retryWhen { cause, attempt ->
        // Firestore usually reconnects itself. A terminal transport error alone does not revoke a verified device.
        val code = (cause as? FirebaseFirestoreException)?.code
        if (code == FirebaseFirestoreException.Code.UNAVAILABLE || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
            delay(1_000L shl attempt.coerceAtMost(5).toInt())
            isCurrentAccount(uid)
        } else false
    }

    suspend fun save(uid: String, expectedRevision: String?, backup: EncryptedSecurityBackup) {
        requireAccount(uid)
        val ref = backupDocument(uid)
        val saved = firestore.runTransaction { transaction ->
            requireAccount(uid)
            val existing = transaction.get(ref)
            val matches = if (existing.exists()) expectedRevision != null && existing.getString("revision") == expectedRevision
                          else expectedRevision == null
            if (!matches) return@runTransaction false
            transaction.set(ref, mapOf(
                "revision" to backup.revision, "nonce" to backup.nonce, "ciphertext" to backup.ciphertext
            ))
            true
        }.await()
        requireAccount(uid)
        if (!saved) throw SecurityBackupConflict()
    }

    private fun backupDocument(uid: String) =
        firestore.collection("users").document(uid).collection("androidSecurity").document("backup")
}

internal class SecurityBackupConflict : IllegalStateException("The security backup changed on another device.")
