package com.radafiq.data.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AppSecurityState(
    val lockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val hasPasscode: Boolean = false,
    val hasRecoveryQuestion: Boolean = false,
    val recoveryQuestion: String = "",
    val isUnlocked: Boolean = false,
    val verifyingCloudChange: Boolean = false,
    val needsCloudRetry: Boolean = false,
    val needsRecoverySetup: Boolean = false,
    val needsRecoveryKey: Boolean = false,
    val hasLegacyPin: Boolean = false,
    val legacyRecoveryQuestion: String? = null,
    val pendingRecoveryKey: String? = null
)

internal class SecurityFlowException(message: String) : IllegalStateException(message)

class AppSecurityRepository internal constructor(
    context: Context,
    private val uid: String?,
    private val backupStore: SecurityBackupStore = SecurityBackupStore(),
    private val onBackupUpdated: (String) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val preferences by lazy { securePreferences("$ENCRYPTED_PREFERENCES_NAME.account.$uid") }
    private val operations = Mutex()
    private val _state = MutableStateFlow(AppSecurityState())
    val state = _state.asStateFlow()
    private val encryptedLegacyPreferences by lazy { securePreferences(ENCRYPTED_PREFERENCES_NAME) }
    private val plainLegacyPreferences by lazy { appContext.getSharedPreferences("radafiq_security", Context.MODE_PRIVATE) }
    private var requireSessionPin = true
    @Volatile private var lockGeneration = 0L

    suspend fun prepare(freshSignIn: Boolean = false) = securityOperation { account ->
        if (freshSignIn) {
            coroutineScope {
                val remote = async { backupStore.load(account) }
                lock(requirePin = true)
                applyConfirmedBackup(account, remote.await())
            }
        } else {
            lock()
            requireSessionPin = preferences.getBoolean("require_pin", false)
            val cached = localCredentials()
            val localRevision = preferences.getString("revision", null)
            if (!preferences.getBoolean("require_cloud_check", false) && cached != null && localRevision != null) {
                publish(cached, unlocked = false)
            } else {
                applyConfirmedBackup(account, backupStore.load(account), cached, localRevision)
            }
        }
    }

    suspend fun observeSecurityChanges() {
        val owner = checkNotNull(uid)
        try {
            backupStore.confirmedRevisions(owner).collect { revision ->
                securityOperation { account ->
                    if (preferences.getString("revision", null) != revision && !_state.value.needsRecoveryKey) {
                        blockUntilVerified()
                        // A local PIN change may have committed while the listener callback was queued.
                        applyConfirmedBackup(account, backupStore.load(account))
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            securityOperation { blockUntilVerified(needsRetry = true) }
            throw error
        }
    }

    @Synchronized private fun blockUntilVerified(needsRetry: Boolean = false) {
        lockGeneration++
        _state.value = AppSecurityState(verifyingCloudChange = true, needsCloudRetry = needsRetry)
        requireSessionPin = true
        check(preferences.edit().putBoolean("require_cloud_check", true).commit())
    }

    private suspend fun applyConfirmedBackup(
        account: String, remote: EncryptedSecurityBackup?, cached: SecurityCredentials? = localCredentials(),
        localRevision: String? = preferences.getString("revision", null)
    ) {
        when {
            remote == null -> {
                if (localRevision != null) throw SecurityFlowException("The account security backup could not be found.")
                publish(cached, unlocked = false)
                if (cached == null) {
                    // Earlier versions stored the lock without an account owner.
                    // Offer migration, but only bind it after the user proves they know the old secret.
                    val legacy = legacyMigration.withLock { runCatching { availableLegacy(account) }.getOrNull() }
                    _state.value = _state.value.copy(
                        hasLegacyPin = legacy != null, legacyRecoveryQuestion = legacy?.recoveryQuestion
                    )
                }
            }
            remote.revision == localRevision && cached != null -> publish(cached, unlocked = false)
            else -> {
                val key = preferences.getString("recovery_key", null)
                val restored = key?.let { runCatching { decrypt(account, it, remote) }.getOrNull() }
                if (restored == null) {
                    blockUntilVerified()
                    _state.value = AppSecurityState(needsRecoveryKey = true)
                } else {
                    storeLocally(restored, key, remote.revision, resetBiometrics = true)
                    publish(restored, unlocked = false)
                }
            }
        }
        if (!_state.value.needsRecoveryKey) check(preferences.edit().remove("require_cloud_check").commit())
    }

    suspend fun migrateLegacyPin(passcode: String) = migrateLegacy { _, legacy ->
        verifyLegacy(Attempt.PIN, passcode.trim(), legacy)
        legacy.credentials.copy(pin = LocalVerifier.create(passcode.trim()))
    }

    suspend fun migrateLegacyRecovery(answer: String, passcode: String, reauthenticate: suspend () -> Unit) =
        migrateLegacy { account, legacy ->
            check(legacy.recoveryQuestion != null)
            val normalized = normalizeRecoveryAnswer(answer)
            verifyLegacy(Attempt.RECOVERY, "recovery:$normalized", legacy)
            withContext(Dispatchers.Main) { reauthenticate() }
            backupStore.requireAccount(account)
            require(isValidPasscode(passcode))
            legacy.credentials.copy(
                pin = LocalVerifier.create(passcode),
                recoveryAnswer = LocalVerifier.create("recovery:$normalized")
            )
        }

    private suspend fun migrateLegacy(
        verifyAndUpdate: suspend (String, LegacySecurity) -> SecurityCredentials
    ) = authenticate { account, attempt ->
        legacyMigration.withLock {
            check(_state.value.hasLegacyPin && localCredentials() == null && !_state.value.needsRecoveryKey)
            val legacy = availableLegacy(account)
                ?: throw SecurityFlowException("This device’s previous lock is unavailable. Sign in again to refresh security setup.")
            val migrated = verifyAndUpdate(account, legacy)
            requireActiveAttempt(attempt)
            // Retain an ownership marker if the upload succeeds but the app stops before cleanup.
            check(encryptedLegacyPreferences.edit().putString("legacy_claim_uid", account).commit())
            saveBackup(account, migrated, attempt, resetBiometrics = true)
            for (source in listOf(encryptedLegacyPreferences, plainLegacyPreferences)) {
                source.edit().remove("passcode_hash").remove("passcode_salt")
                    .remove("recovery_question").remove("recovery_answer_hash").remove("recovery_answer_salt")
                    .remove("failed_attempts").remove("locked_until_ms")
                    .remove("biometric_enabled").remove("lock_enabled").apply()
            }
            migrated
        }
    }

    private fun verifyLegacy(attempt: Attempt, secret: String, legacy: LegacySecurity) {
        val prefs = encryptedLegacyPreferences
        if (!prefs.contains("legacy_attempts_initialized")) {
            check(prefs.edit()
                .putInt("PIN_failures", legacy.source.getInt("failed_attempts", 0))
                .putLong("PIN_blocked_until", legacy.source.getLong("locked_until_ms", 0))
                .putBoolean("legacy_attempts_initialized", true).commit())
        }
        val verifier = if (attempt == Attempt.PIN) legacy.credentials.pin else checkNotNull(legacy.credentials.recoveryAnswer)
        verify(attempt, secret, verifier, prefs)
    }

    suspend fun restoreSecurityBackup(recoveryKey: String) = restoreConfirmedBackup(recoveryKey, null)

    internal suspend fun restoreDriveSecurityBackup(recoveryKey: String, driveCopy: EncryptedSecurityBackup) =
        restoreConfirmedBackup(recoveryKey, driveCopy)

    private suspend fun restoreConfirmedBackup(recoveryKey: String, driveCopy: EncryptedSecurityBackup?) = securityOperation { account ->
        check(_state.value.needsRecoveryKey)
        val remote = backupStore.load(account)
            ?: throw SecurityFlowException("The account security backup could not be found.")
        if (driveCopy != null && driveCopy != remote) {
            throw SecurityFlowException("This Drive copy is out of date or belongs to another account. Use the current cloud backup.")
        }
        val key = recoveryKey.trim()
        val restored = runCatching { decrypt(account, key, driveCopy ?: remote) }.getOrElse {
            throw SecurityFlowException("This recovery key could not open the backup.")
        }
        storeLocally(restored, key, remote.revision, resetBiometrics = true)
        check(preferences.edit().remove("show_recovery_key").remove("require_cloud_check").commit())
        publish(restored, unlocked = false)
    }

    suspend fun setPasscode(passcode: String, question: String, answer: String) = authenticate { account, attempt ->
        val current = _state.value
        check(!current.verifyingCloudChange && !current.needsRecoveryKey && (localCredentials() == null || (current.isUnlocked && current.needsRecoverySetup)))
        backupStore.requirePrivateAnswer(account, passcode, answer)
        val credentials = newCredentials(passcode, question, answer)
        saveBackup(account, credentials, attempt)
        credentials
    }

    suspend fun updatePasscode(current: String, passcode: String, question: String, answer: String) =
        authenticate(acceptPin = false) { account, attempt ->
            check(_state.value.isUnlocked && _state.value.pendingRecoveryKey == null)
            val old = checkNotNull(localCredentials())
            verify(Attempt.PIN, current.trim(), old.pin)
            require(isValidPasscode(passcode))
            val credentials = if (answer.isBlank() && question == old.question && old.recoveryAnswer != null) {
                old.copy(pin = LocalVerifier.create(passcode))
            } else {
                backupStore.requirePrivateAnswer(account, passcode, answer)
                newCredentials(passcode, question, answer)
            }
            saveBackup(account, credentials, attempt)
            credentials
        }

    suspend fun unlockWithPasscode(passcode: String) = authenticate { account, attempt ->
        check(_state.value.hasPasscode && !_state.value.needsRecoveryKey)
        val old = checkNotNull(localCredentials())
        verify(Attempt.PIN, passcode.trim(), old.pin)
        if (!preferences.contains("revision")) {
            val updated = old.copy(pin = LocalVerifier.create(passcode.trim()))
            saveBackup(account, updated, attempt)
            updated
        } else old
    }

    suspend fun resetPasscodeWithRecovery(answer: String, passcode: String, reauthenticate: suspend () -> Unit) =
        authenticate { account, attempt ->
            check(_state.value.hasRecoveryQuestion && !_state.value.needsRecoveryKey)
            val old = checkNotNull(localCredentials())
            check(old.recoveryAnswer != null)
            val normalized = normalizeRecoveryAnswer(answer)
            verify(Attempt.RECOVERY, "recovery:$normalized", old.recoveryAnswer)
            // The question recovers only the app lock after fresh Google authentication.
            withContext(Dispatchers.Main) { reauthenticate() }
            requireActiveAttempt(attempt)
            backupStore.requireAccount(account)
            check(isValidPasscode(passcode))
            val credentials = old.copy(
                pin = LocalVerifier.create(passcode),
                recoveryAnswer = old.recoveryAnswer.keepOrUpgrade("recovery:$normalized")
            )
            saveBackup(account, credentials, attempt, resetBiometrics = true)
            credentials
        }

    @Synchronized fun acknowledgeRecoveryKey() {
        val current = _state.value
        if (!current.isUnlocked || current.pendingRecoveryKey == null) return
        check(preferences.edit().remove("show_recovery_key").commit())
        _state.value = current.copy(pendingRecoveryKey = null)
    }

    suspend fun revealRecoveryKey(passcode: String): String {
        val attempt = lockGeneration
        return securityOperation { account ->
            check(_state.value.isUnlocked)
            verify(Attempt.PIN, passcode.trim(), checkNotNull(localCredentials()).pin)
            synchronized(this@AppSecurityRepository) {
                requireActiveAttempt(attempt)
                backupStore.requireAccount(account)
                checkNotNull(preferences.getString("recovery_key", null))
            }
        }
    }

    @Synchronized fun setLockEnabled(enabled: Boolean) {
        if (!_state.value.isUnlocked || !_state.value.hasPasscode) return
        check(preferences.edit().putBoolean("lock_enabled", enabled).commit())
        _state.value = _state.value.copy(lockEnabled = enabled)
    }

    @Synchronized fun setBiometricEnabled(enabled: Boolean) {
        if (!_state.value.isUnlocked || !_state.value.hasPasscode) return
        check(preferences.edit().putBoolean("biometric_enabled", enabled).commit())
        _state.value = _state.value.copy(biometricEnabled = enabled)
    }

    fun biometricAttempt() = lockGeneration

    @Synchronized fun unlockWithBiometric(attempt: Long) {
        val current = _state.value
        if (attempt != lockGeneration || requireSessionPin || !current.hasPasscode || !current.biometricEnabled ||
            current.needsRecoveryKey || !backupStore.isCurrentAccount(uid)) return
        val pendingKey = if (preferences.getBoolean("show_recovery_key", false)) preferences.getString("recovery_key", null) else null
        _state.compareAndSet(current, current.copy(isUnlocked = true, pendingRecoveryKey = pendingKey))
    }

    @Synchronized fun lock(requirePin: Boolean = false) {
        lockGeneration++
        if (requirePin && uid != null) requirePinOnNextOpen()
        _state.value = _state.value.copy(
            isUnlocked = false,
            biometricEnabled = _state.value.biometricEnabled && !requirePin,
            pendingRecoveryKey = null
        )
    }

    private fun requirePinOnNextOpen() {
        requireSessionPin = true
        check(preferences.edit().putBoolean("require_pin", true).putBoolean("require_cloud_check", true).commit())
    }

    private fun acceptSessionPin() {
        if (preferences.contains("require_pin")) check(preferences.edit().remove("require_pin").commit())
        requireSessionPin = false
    }

    private fun requireActiveAttempt(attempt: Long) {
        if (attempt != lockGeneration) throw SecurityFlowException("The app was locked. Unlock again to continue.")
    }

    private suspend fun authenticate(acceptPin: Boolean = true, verify: suspend (String, Long) -> SecurityCredentials) {
        val attempt = lockGeneration
        securityOperation { account ->
            requireActiveAttempt(attempt)
            val credentials = verify(account, attempt)
            synchronized(this@AppSecurityRepository) {
                backupStore.requireAccount(account)
                if (attempt != lockGeneration) {
                    // A credential write may already have committed. Keep it, but require a new unlock.
                    publish(credentials, unlocked = false)
                    throw SecurityFlowException("The app was locked. Unlock again to continue.")
                }
                if (acceptPin) acceptSessionPin()
                publish(credentials, unlocked = true)
            }
        }
    }

    private suspend fun <T> securityOperation(block: suspend (String) -> T): T = withContext(Dispatchers.IO) {
        operations.withLock {
            val account = checkNotNull(uid)
            backupStore.requireAccount(account)
            block(account)
        }
    }

    private suspend fun saveBackup(account: String, credentials: SecurityCredentials, attempt: Long, resetBiometrics: Boolean = false) {
        requireActiveAttempt(attempt)
        val revision = preferences.getString("revision", null)
        val existingKey = preferences.getString("recovery_key", null)
        val key = existingKey ?: SecurityBackupCipher.generateKey()
        if (revision == null) {
            // Save the key before uploading so a process restart can open an upload that committed.
            check(preferences.edit().putString("recovery_key", key).putBoolean("show_recovery_key", true).commit())
        }
        val encrypted = SecurityBackupCipher.encrypt(account, key, credentials.toJson())
        try {
            backupStore.save(account, revision, encrypted)
        } catch (cancelled: CancellationException) {
            // Cancelling the wait does not cancel Firestore's transaction. Require a confirmed revision.
            blockUntilVerified(needsRetry = true)
            throw cancelled
        } catch (conflict: SecurityBackupConflict) {
            blockUntilVerified(needsRetry = true)
            throw SecurityFlowException("Your app lock changed on another device. Verify it again.")
        }
        storeLocally(credentials, key, encrypted.revision, resetBiometrics, resetAttempts = true)
        onBackupUpdated(account)
    }

    private fun storeLocally(
        credentials: SecurityCredentials, key: String, revision: String,
        resetBiometrics: Boolean, resetAttempts: Boolean = false
    ) {
        val edit = preferences.edit()
            .putString("credentials", credentials.toJson())
            .putString("recovery_key", key)
            .putString("revision", revision)
        if (resetBiometrics) edit.putBoolean("biometric_enabled", false)
        if (resetAttempts) Attempt.entries.forEach { edit.remove("${it.name}_failures").remove("${it.name}_blocked_until") }
        check(edit.commit())
    }

    @Synchronized private fun publish(credentials: SecurityCredentials?, unlocked: Boolean) {
        val hasPrivateRecovery = credentials?.recoveryAnswer?.canVerify == true && credentials.question.isNotBlank() &&
            !credentials.question.equals("What is your email ID?", ignoreCase = true)
        _state.value = AppSecurityState(
            lockEnabled = credentials != null && preferences.getBoolean("lock_enabled", true),
            biometricEnabled = credentials != null && !requireSessionPin && preferences.getBoolean("biometric_enabled", false),
            hasPasscode = credentials != null,
            hasRecoveryQuestion = hasPrivateRecovery,
            recoveryQuestion = credentials?.question.orEmpty(),
            isUnlocked = unlocked,
            needsRecoverySetup = credentials != null && !hasPrivateRecovery,
            pendingRecoveryKey = if (unlocked && preferences.getBoolean("show_recovery_key", false)) {
                preferences.getString("recovery_key", null)
            } else null
        )
    }

    private fun verify(
        attempt: Attempt, secret: String, verifier: LocalVerifier, attemptsStore: SharedPreferences = preferences
    ) {
        val failureKey = "${attempt.name}_failures"
        val untilKey = "${attempt.name}_blocked_until"
        val now = System.currentTimeMillis()
        val remaining = attemptsStore.getLong(untilKey, 0L) - now
        if (remaining > 0) {
            throw SecurityFlowException("Too many attempts. Try again in ${(remaining + 999) / 1000} seconds.")
        }
        val passed = secret.length <= 520 && verifier.matches(secret)
        if (passed) {
            if (attemptsStore.contains(failureKey) || attemptsStore.contains(untilKey)) {
                check(attemptsStore.edit().remove(failureKey).remove(untilKey).commit())
            }
            return
        }
        val attempts = (attemptsStore.getInt(failureKey, 0) + 1).coerceAtMost(10)
        val seconds = when {
            attempts >= 10 -> 600
            attempts >= 7 -> 120
            attempts >= 5 -> 30
            else -> 0
        }
        val lockoutUntil = System.currentTimeMillis() + seconds * 1000L
        check(attemptsStore.edit().putInt(failureKey, attempts).putLong(untilKey, lockoutUntil).commit())
        throw SecurityFlowException(if (seconds > 0) "Too many attempts. Try again in $seconds seconds."
            else if (attempt == Attempt.PIN) "Incorrect PIN." else "Incorrect recovery answer.")
    }

    private fun localCredentials() = preferences.getString("credentials", null)?.let(SecurityCredentials::fromJson)

    private fun decrypt(uid: String, key: String, remote: EncryptedSecurityBackup) =
        SecurityCredentials.fromJson(SecurityBackupCipher.decrypt(uid, key, remote))

    private fun availableLegacy(account: String): LegacySecurity? {
        val encrypted = encryptedLegacyPreferences
        val claimedBy = encrypted.getString("legacy_claim_uid", null)
        if (claimedBy != null && claimedBy != account) return null
        val source = if (encrypted.contains("passcode_hash")) encrypted else plainLegacyPreferences
        val pinHash = source.getString("passcode_hash", null) ?: return null
        val pinSalt = source.getString("passcode_salt", null).orEmpty()
        val recoveryHash = source.getString("recovery_answer_hash", null)
        val recoverySalt = source.getString("recovery_answer_salt", null) ?: pinSalt
        val credentials = SecurityCredentials(
            LocalVerifier(pinSalt, pinHash),
            source.getString("recovery_question", null).orEmpty(),
            recoveryHash?.let { LocalVerifier(recoverySalt, it) }
        )
        val question = credentials.question.takeIf {
            credentials.recoveryAnswer?.canVerify == true && it.isNotBlank() &&
                !it.equals("What is your email ID?", ignoreCase = true)
        }
        return LegacySecurity(source, credentials, question)
    }

    private fun securePreferences(name: String): SharedPreferences = EncryptedSharedPreferences.create(
        appContext, name,
        MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private enum class Attempt { PIN, RECOVERY }
    private data class LegacySecurity(
        val source: SharedPreferences, val credentials: SecurityCredentials, val recoveryQuestion: String?
    )

    private companion object {
        const val ENCRYPTED_PREFERENCES_NAME = "radafiq_security_secure"
        val legacyMigration = Mutex()
    }
}

internal fun normalizeRecoveryAnswer(answer: String): String = answer.trim().lowercase(Locale.ROOT)

private fun isValidPasscode(passcode: String): Boolean = passcode.length == 6 && passcode.all { it in '0'..'9' }

private fun newCredentials(passcode: String, question: String, answer: String): SecurityCredentials {
    require(isValidPasscode(passcode) && question.isNotBlank() && question.length <= 256)
    val normalized = normalizeRecoveryAnswer(answer)
    require(normalized.length in 6..512)
    return SecurityCredentials(LocalVerifier.create(passcode), question, LocalVerifier.create("recovery:$normalized"))
}

private data class SecurityCredentials(val pin: LocalVerifier, val question: String, val recoveryAnswer: LocalVerifier?) {
    fun toJson(): String = JSONObject()
        .put("pin", pin.toJson())
        .put("question", question)
        .put("answer", recoveryAnswer?.toJson())
        .toString()

    companion object {
        fun fromJson(text: String): SecurityCredentials = JSONObject(text).let { value ->
            SecurityCredentials(
                LocalVerifier.fromJson(value.getJSONObject("pin")),
                value.getString("question").also { require(it.length <= 256) },
                value.optJSONObject("answer")?.let(LocalVerifier::fromJson)
            )
        }
    }
}

private data class LocalVerifier(val salt: String, val hash: String) {
    val canVerify: Boolean
        get() = !hash.startsWith(OLD_PREFIX) || Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    fun matches(secret: String): Boolean {
        if (!canVerify) throw SecurityFlowException("This previous PIN needs Android 8 or later for verification.")
        val candidate = when {
            hash.startsWith(NEW_PREFIX) -> NEW_PREFIX + derive(secret, salt, "PBKDF2WithHmacSHA1", NEW_ITERATIONS, 160)
            hash.startsWith(PREVIOUS_PREFIX) ->
                PREVIOUS_PREFIX + derive(secret, salt, "PBKDF2WithHmacSHA1", NEW_ITERATIONS, 256)
            hash.startsWith(OLD_PREFIX) -> OLD_PREFIX + derive(secret, salt, "PBKDF2WithHmacSHA256", 150_000, 256)
            else -> MessageDigest.getInstance("SHA-256").digest("$salt:$secret".toByteArray()).toHex()
        }
        return MessageDigest.isEqual(hash.toByteArray(), candidate.toByteArray())
    }

    fun toJson(): JSONObject = JSONObject().put("salt", salt).put("hash", hash)

    // The recovery answer has just been authenticated and is unchanged. Upgrade only older formats.
    fun keepOrUpgrade(secret: String) = if (hash.startsWith(NEW_PREFIX)) this else create(secret)

    companion object {
        // Platform PBKDF2-HMAC-SHA1 is also available on Android 7. Android added SHA-256 PBKDF2 in API 26.
        // A verifier uses one 160-bit output block at the full work factor.
        private const val NEW_PREFIX = "pbkdf2-sha1:1300000:160:"
        private const val PREVIOUS_PREFIX = "pbkdf2-sha1:1300000:"
        private const val NEW_ITERATIONS = 1_300_000
        private const val OLD_PREFIX = "pbkdf2:150000:"

        fun create(secret: String): LocalVerifier {
            val salt = ByteArray(16).also(SecureRandom()::nextBytes).toHex()
            return LocalVerifier(salt, NEW_PREFIX + derive(secret, salt, "PBKDF2WithHmacSHA1", NEW_ITERATIONS, 160))
        }

        fun fromJson(value: JSONObject): LocalVerifier = LocalVerifier(value.getString("salt"), value.getString("hash")).also {
            require(it.salt.length <= 64 && it.hash.isNotBlank() && it.hash.length <= 128)
        }

        private fun derive(secret: String, salt: String, algorithm: String, iterations: Int, bits: Int): String {
            val saltBytes = salt.toByteArray(Charsets.UTF_8)
            // Match the existing verifier byte for byte. Other passwords and legacy algorithms
            // continue through the platform provider.
            if (algorithm == "PBKDF2WithHmacSHA1" && iterations == NEW_ITERATIONS && isValidPasscode(secret)) {
                OfflinePinKdf.derive(secret, saltBytes, bits / 8)?.let { bytes ->
                    return try { bytes.toHex() } finally { bytes.fill(0) }
                }
            }
            val spec = PBEKeySpec(secret.toCharArray(), saltBytes, iterations, bits)
            return try {
                SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded.toHex()
            } finally {
                spec.clearPassword()
            }
        }
    }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
