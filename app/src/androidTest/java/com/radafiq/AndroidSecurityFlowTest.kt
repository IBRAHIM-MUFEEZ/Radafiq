package com.radafiq

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.security.NetworkSecurityPolicy
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.radafiq.data.security.AppSecurityRepository
import com.radafiq.data.security.RecoveryKeyVault
import com.radafiq.data.security.OfflinePinKdf
import com.radafiq.data.security.SecurityBackupConflict
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.radafiq.data.security.SecurityBackupCipher
import com.radafiq.data.security.SecurityBackupStore
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidSecurityFlowTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun nativePinVerifierMatchesTheInstalledPlatformForBothExistingFormats() = runBlocking {
        val pin = fixturePin()
        val salt = UUID.randomUUID().toString().toByteArray(Charsets.UTF_8)
        for (bits in listOf(160, 256)) {
            var expected = byteArrayOf()
            var actual = byteArrayOf()
            recordSamples("platform_pin_kdf_$bits", if (bits == 160) 5 else 1) {
                val spec = PBEKeySpec(pin.toCharArray(), salt, 1_300_000, bits)
                try {
                    expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
                } finally {
                    spec.clearPassword()
                }
            }
            recordSamples("native_pin_kdf_$bits", if (bits == 160) 5 else 1) {
                actual = checkNotNull(OfflinePinKdf.derive(pin, salt, bits / 8))
            }
            assertTrue(expected.contentEquals(actual))
        }
    }

    @Test
    fun debugEmulatorRouteLeavesOtherCleartextBlocked() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertTrue(policy.isCleartextTrafficPermitted("10.0.2.2"))
        assertFalse(policy.isCleartextTrafficPermitted("example.test"))
    }

    @Test
    fun encryptedBackupRequiresTheSameAccountAndRecoveryKey() {
        val key = SecurityBackupCipher.generateKey()
        val payload = """{"question":"Private phrase","pin":"fixture verifier"}"""
        val backup = SecurityBackupCipher.encrypt("fixture-a", key, payload)
        assertFalse(backup.ciphertext.contains("Private phrase"))
        assertEquals(payload, SecurityBackupCipher.decrypt("fixture-a", key, backup))
        assertTrue(SecurityBackupCipher.encrypt("fixture-a", key, payload).nonce != backup.nonce)
        assertTrue(runCatching { SecurityBackupCipher.decrypt("fixture-b", key, backup) }.isFailure)
        assertTrue(runCatching { SecurityBackupCipher.decrypt("fixture-a", SecurityBackupCipher.generateKey(), backup) }.isFailure)
        assertTrue(runCatching { SecurityBackupCipher.decrypt("fixture-a", key, backup.copy(revision = "changed")) }.isFailure)
    }

    @Test
    fun pinAndRecoveryStayWithTheAccountAcrossSignOutAndDeviceRestore() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val email = "${UUID.randomUUID()}@example.test"
            val password = "example-password-only-on-emulator"
            runAccountRestoreCheck(auth, db, store, email, password)
        }
    }

    @Test
    fun verifiedDeviceUnlocksOfflineAndRelocksWhenRemotePinChanges() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val uid = checkNotNull(auth.signInAnonymously().await().user).uid
            val device = legacyContext()
            val original = AppSecurityRepository(device, uid, store)
            original.prepare()
            original.setPasscode("782651", "Private phrase?", "Synthetic test phrase")
            val key = checkNotNull(original.state.value.pendingRecoveryKey)
            original.acknowledgeRecoveryKey()
            original.setBiometricEnabled(true)

            val otherDevice = AppSecurityRepository(legacyContext(), uid, store)
            otherDevice.prepare()
            otherDevice.restoreSecurityBackup(key)
            otherDevice.unlockWithPasscode("782651")
            otherDevice.updatePasscode("782651", "645318", "Updated private phrase?", "New synthetic phrase")

            db.disableNetwork().await()
            val returning = AppSecurityRepository(device, uid, store)
            withTimeout(2_000) { returning.prepare() }
            assertFalse(returning.state.value.isUnlocked)
            assertTrue(returning.state.value.biometricEnabled)
            val watcher = launch { returning.observeSecurityChanges() }
            try {
                returning.unlockWithBiometric(returning.biometricAttempt())
                assertTrue(returning.state.value.isUnlocked)
                returning.lock()
                returning.unlockWithPasscode("782651")
                assertTrue(returning.state.value.isUnlocked)
                db.enableNetwork().await()
                withTimeout(10_000) { returning.state.first { it.recoveryQuestion == "Updated private phrase?" } }
                assertFalse(returning.state.value.isUnlocked)
                assertFalse(returning.state.value.biometricEnabled)
                assertTrue(runCatching { returning.unlockWithPasscode("782651") }.isFailure)
                returning.unlockWithPasscode("645318")
                returning.setBiometricEnabled(true)
                returning.lock(requirePin = true)
                val signedBackIn = AppSecurityRepository(device, uid, store)
                db.disableNetwork().await()
                assertTrue(runCatching { signedBackIn.prepare() }.isFailure)
                val unknownDevice = AppSecurityRepository(legacyContext(), uid, store)
                assertTrue(runCatching { unknownDevice.prepare() }.isFailure)
                db.enableNetwork().await()
                signedBackIn.prepare(freshSignIn = true)
                signedBackIn.unlockWithBiometric(signedBackIn.biometricAttempt())
                assertFalse(signedBackIn.state.value.isUnlocked)
            } finally {
                watcher.cancelAndJoin()
            }
        }
    }

    @Test
    fun signedOutUpgradeMigratesPreviousPinOnlyAfterProofAndPreservesRecovery() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val isolated = legacyContext()
            val legacy = seedLegacy(isolated, "What was your first pet's name?", encrypted = true)
            val signedOut = AppSecurityRepository(isolated, null, backupStore = store)
            assertTrue(runCatching { signedOut.prepare() }.isFailure)
            assertTrue(legacy.contains("passcode_hash"))
            val user = checkNotNull(auth.signInAnonymously().await().user)
            val ref = db.collection("users").document(user.uid).collection("androidSecurity").document("backup")
            val migrated = AppSecurityRepository(isolated, user.uid, backupStore = store)
            migrated.prepare()
            assertTrue(migrated.state.value.hasLegacyPin)
            assertFalse(migrated.state.value.hasPasscode)
            assertFalse(migrated.state.value.isUnlocked)
            assertFalse(ref.get(Source.SERVER).await().exists())
            assertTrue(runCatching { migrated.migrateLegacyPin("111111") }.isFailure)
            assertTrue(legacy.contains("passcode_hash"))
            assertFalse(ref.get(Source.SERVER).await().exists())
            migrated.migrateLegacyPin("782651")
            assertTrue(migrated.state.value.isUnlocked)
            assertNotNull(migrated.state.value.pendingRecoveryKey)
            assertFalse(legacy.contains("passcode_hash"))
            assertTrue(ref.get(Source.SERVER).await().exists())
            migrated.acknowledgeRecoveryKey()
            migrated.prepare()
            assertFalse(migrated.state.value.isUnlocked)
            var googleConfirmed = false
            migrated.resetPasscodeWithRecovery("  aCORN gLACIER ", "645318") { googleConfirmed = true }
            assertTrue(googleConfirmed)
            migrated.lock(requirePin = true)
            assertTrue(runCatching { migrated.unlockWithPasscode("782651") }.isFailure)
            migrated.unlockWithPasscode("645318")
            assertTrue(migrated.state.value.isUnlocked)
        }
    }

    @Test
    fun signedOutUpgradeCanRecoverWithPrivateAnswerAndFreshAccountConfirmation() = runBlocking {
        withSecurityEmulators { auth, _, store ->
            val isolated = legacyContext()
            val legacy = seedLegacy(isolated, "What was your first pet's name?")
            val user = checkNotNull(auth.signInAnonymously().await().user)
            val repo = AppSecurityRepository(isolated, user.uid, backupStore = store)
            repo.prepare()
            assertEquals("What was your first pet's name?", repo.state.value.legacyRecoveryQuestion)
            assertTrue(runCatching {
                repo.migrateLegacyRecovery("ACORN GLACIER", "645318") { error("Confirmation cancelled") }
            }.isFailure)
            assertTrue(legacy.contains("passcode_hash"))
            assertFalse(repo.state.value.isUnlocked)
            assertFalse(repo.state.value.hasPasscode)
            repo.migrateLegacyRecovery("  acorn GLACIER  ", "645318") {}
            assertTrue(repo.state.value.hasPasscode)
            assertTrue(repo.state.value.isUnlocked)
            assertNotNull(repo.state.value.pendingRecoveryKey)
            assertFalse(legacy.contains("passcode_hash"))
        }
    }

    @Test
    fun unboundLegacyEmailQuestionRequiresThePreviousPin() = runBlocking {
        withSecurityEmulators { auth, _, store ->
            val isolated = legacyContext()
            seedLegacy(isolated, "What is your email ID?")
            val user = checkNotNull(auth.signInAnonymously().await().user)
            val repo = AppSecurityRepository(isolated, user.uid, backupStore = store)
            repo.prepare()
            assertTrue(repo.state.value.hasLegacyPin)
            assertEquals(null, repo.state.value.legacyRecoveryQuestion)
            assertTrue(runCatching { repo.migrateLegacyRecovery("Acorn GLACIER", "645318") {} }.isFailure)
            repo.migrateLegacyPin("782651")
            assertTrue(repo.state.value.needsRecoverySetup)
        }
    }

    @Test
    fun freshRestoreAndStaleDeviceConflictPreserveWinningCredentials() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val uid = checkNotNull(auth.signInAnonymously().await().user).uid
            val pin = fixturePin()
            val winningPin = nextPin(pin)
            val answer = UUID.randomUUID().toString()
            var queuedBackups = 0
            val first = AppSecurityRepository(legacyContext(), uid, store, onBackupUpdated = { changedAccount ->
                check(changedAccount == uid)
                queuedBackups++
            })
            first.prepare()
            first.setPasscode(pin, "Fixture question A?", answer)
            val originalBackup = checkNotNull(store.load(uid))
            val ledger = com.radafiq.data.repository.FirebaseRepository(db, uid).exportBackup()
            val serializer = com.radafiq.data.backup.BackupJsonSerializer
            val driveJson = serializer.toDriveJson(ledger, originalBackup)
            val driveCopy = checkNotNull(serializer.readDriveSecurity(driveJson))
            assertTrue(driveCopy == originalBackup)
            assertTrue(serializer.fromJson(driveJson) == serializer.fromJson(serializer.toJson(ledger)))
            assertTrue(serializer.readDriveSecurity(serializer.toJson(ledger)) == null)
            val vault = RecoveryKeyVault(uid)
            val entry = vault.saveRequest(checkNotNull(first.state.value.pendingRecoveryKey))
            val credential = PasswordCredential(entry.id, entry.password)
            val clip = com.radafiq.ui.sensitiveRecoveryKeyClip(entry.password)
            assertTrue(clip.description.extras.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE))
            assertTrue(clip.itemCount == 1 && clip.getItemAt(0).text == entry.password)
            val option = vault.restoreRequest().credentialOptions.single() as GetPasswordOption
            assertTrue(option.allowedUserIds == setOf(entry.id) && !option.isAutoSelectAllowed)
            assertTrue(runCatching { RecoveryKeyVault("other-fixture").keyFrom(credential) }.isFailure)
            first.acknowledgeRecoveryKey()

            val otherDevice = legacyContext()
            val other = AppSecurityRepository(otherDevice, uid, store)
            other.prepare()
            assertTrue(other.state.value.needsRecoveryKey)
            db.disableNetwork().await()
            assertTrue(runCatching { other.restoreDriveSecurityBackup(vault.keyFrom(credential), driveCopy) }.isFailure)
            db.enableNetwork().await()
            assertTrue(runCatching { other.restoreSecurityBackup(SecurityBackupCipher.generateKey()) }.isFailure)
            assertTrue(runCatching {
                other.restoreDriveSecurityBackup(vault.keyFrom(credential), driveCopy.copy(ciphertext = "invalid"))
            }.isFailure)
            other.restoreDriveSecurityBackup(vault.keyFrom(credential), driveCopy)
            assertTrue(!other.state.value.isUnlocked && other.state.value.recoveryQuestion == "Fixture question A?")
            other.unlockWithPasscode(pin)
            first.updatePasscode(pin, winningPin, "Fixture question B?", answer)
            assertEquals(2, queuedBackups)
            val newDevice = AppSecurityRepository(legacyContext(), uid, store)
            newDevice.prepare()
            assertTrue(runCatching { newDevice.restoreDriveSecurityBackup(vault.keyFrom(credential), driveCopy) }.isFailure)
            assertTrue(newDevice.state.value.needsRecoveryKey && !newDevice.state.value.isUnlocked)
            assertTrue(runCatching { other.updatePasscode(pin, nextPin(winningPin), "Fixture question C?", answer) }.isFailure)
            assertTrue(other.state.value.needsCloudRetry && !other.state.value.isUnlocked)
            db.disableNetwork().await()
            val restarted = AppSecurityRepository(otherDevice, uid, store)
            assertTrue(runCatching { restarted.prepare() }.isFailure)
            db.enableNetwork().await()
            restarted.prepare()
            assertTrue(restarted.state.value.recoveryQuestion == "Fixture question B?")
            assertTrue(runCatching { restarted.unlockWithPasscode(pin) }.isFailure)
            restarted.unlockWithPasscode(winningPin)
            assertTrue(restarted.state.value.isUnlocked)
        }
    }

    @Test
    fun failedRecoveryAndInterruptedConfirmationLeaveTheExistingPinInForce() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val uid = checkNotNull(auth.signInAnonymously().await().user).uid
            val repo = AppSecurityRepository(legacyContext(), uid, store)
            val pin = fixturePin()
            val answer = UUID.randomUUID().toString()
            repo.prepare()
            repo.setPasscode(pin, "Fixture question?", answer)
            repo.acknowledgeRecoveryKey()
            repo.setBiometricEnabled(true)
            repo.lock()
            val priorAttempt = repo.biometricAttempt()
            repo.lock()
            repo.unlockWithBiometric(priorAttempt)
            assertFalse(repo.state.value.isUnlocked)
            val revision = checkNotNull(store.load(uid)).revision
            var confirmations = 0
            assertTrue(runCatching {
                repo.resetPasscodeWithRecovery(UUID.randomUUID().toString(), nextPin(pin)) { confirmations++ }
            }.isFailure)
            assertEquals(0, confirmations)
            assertTrue(runCatching {
                repo.resetPasscodeWithRecovery(answer, nextPin(pin)) { error("Fixture confirmation cancelled") }
            }.isFailure)
            assertTrue(runCatching {
                repo.resetPasscodeWithRecovery(answer, nextPin(pin)) { repo.lock(requirePin = true) }
            }.isFailure)
            assertFalse(repo.state.value.isUnlocked)
            assertTrue(store.load(uid)?.revision == revision)
            repo.prepare()
            repo.unlockWithPasscode(pin)
            // Firestore transactions use their own RPC path. Disabling listeners/cache networking
            // does not reliably fail a transaction on the local emulator.
            db.terminate().await()
            assertTrue(runCatching { repo.updatePasscode(pin, nextPin(pin), "Fixture question?", "") }.isFailure)
            repo.lock()
            repo.unlockWithPasscode(pin)
            assertTrue(repo.state.value.isUnlocked)
        }
    }

    @Test
    fun concurrentSecurityWritesCommitOnlyOneRevision() = runBlocking {
        withSecurityEmulators { auth, _, store ->
            val uid = checkNotNull(auth.signInAnonymously().await().user).uid
            val key = SecurityBackupCipher.generateKey()
            val original = SecurityBackupCipher.encrypt(uid, key, "{}")
            store.save(uid, null, original)
            val candidates = List(2) { SecurityBackupCipher.encrypt(uid, key, "{}") }
            val results = coroutineScope {
                candidates.map { async { runCatching { store.save(uid, original.revision, it) } } }.awaitAll()
            }
            assertEquals(1, results.count { it.isSuccess })
            assertEquals(1, results.count { it.exceptionOrNull() is SecurityBackupConflict })
            assertTrue(store.load(uid)?.revision == candidates[results.indexOfFirst { it.isSuccess }].revision)
        }
    }

    @Test
    fun confirmedMissingBackupKeepsAnEnrolledDeviceLockedAcrossRestart() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val uid = checkNotNull(auth.signInAnonymously().await().user).uid
            val device = legacyContext()
            val repo = AppSecurityRepository(device, uid, store)
            val pin = fixturePin()
            val answer = UUID.randomUUID().toString()
            repo.prepare()
            repo.setPasscode(pin, "Missing-backup fixture?", answer)
            val key = checkNotNull(repo.state.value.pendingRecoveryKey)
            val export = com.radafiq.data.backup.BackupJsonSerializer.toJson(
                com.radafiq.data.repository.FirebaseRepository(db, uid).exportBackup()
            )
            assertTrue(listOf(key, answer, repo.state.value.recoveryQuestion).none { it in export })
            repo.acknowledgeRecoveryKey()
            val listener = async { runCatching { repo.observeSecurityChanges() } }
            db.collection("users").document(uid).collection("androidSecurity").document("backup").delete().await()
            assertTrue(withTimeout(12_000) { listener.await() }.isFailure)
            assertTrue(repo.state.value.needsCloudRetry && !repo.state.value.isUnlocked)
            assertTrue(runCatching { repo.unlockWithPasscode(pin) }.isFailure)
            db.disableNetwork().await()
            val restarted = AppSecurityRepository(device, uid, store)
            assertTrue(runCatching { restarted.prepare() }.isFailure)
            db.enableNetwork().await()
            assertTrue(runCatching { restarted.prepare() }.isFailure)
            assertFalse(restarted.state.value.isUnlocked)
        }
    }

    @Test
    fun measureVerifiedOfflineUnlockAndEmulatorSecurityRoundTrips() = runBlocking {
        withSecurityEmulators { auth, db, store ->
            val uid = checkNotNull(auth.signInAnonymously().await().user).uid
            val device = legacyContext()
            val pin = fixturePin()
            val repo = AppSecurityRepository(device, uid, store)
            repo.prepare()
            repo.setPasscode(pin, "Timing fixture?", UUID.randomUUID().toString())
            val key = checkNotNull(repo.state.value.pendingRecoveryKey)
            repo.acknowledgeRecoveryKey()
            db.disableNetwork().await()
            recordSamples("offline_verified_prepare", 7) { AppSecurityRepository(device, uid, store).prepare() }
            recordSamples("offline_lock_and_pin", 5) {
                repo.lock()
                repo.unlockWithPasscode(pin)
                check(repo.state.value.isUnlocked)
            }
            db.enableNetwork().await()
            var latest = checkNotNull(store.load(uid)) // warm the connection, outside the timed reads
            recordSamples("emulator_security_server_read", 9) { latest = checkNotNull(store.load(uid)) }
            val payload = SecurityBackupCipher.decrypt(uid, key, latest)
            val prepared = List(9) { SecurityBackupCipher.encrypt(uid, key, payload) }.iterator()
            recordSamples("emulator_security_conditional_write", 9) {
                val next = prepared.next()
                store.save(uid, latest.revision, next)
                latest = next
            }
        }
    }

    @Test
    fun measureReturningSignInAndRecoveryOnEmulator() = runBlocking {
        withSecurityEmulators { auth, _, store ->
            val email = "${UUID.randomUUID()}@example.test"
            val password = UUID.randomUUID().toString()
            val uid = checkNotNull(auth.createUserWithEmailAndPassword(email, password).await().user).uid
            val device = legacyContext()
            val answer = UUID.randomUUID().toString()
            var pin = fixturePin()
            var repo = AppSecurityRepository(device, uid, store)
            repo.prepare()
            repo.setPasscode(pin, "Timing fixture?", answer)
            val key = checkNotNull(repo.state.value.pendingRecoveryKey)
            repo.acknowledgeRecoveryKey()
            recordSamples("emulator_auth_and_fresh_lock", 5) {
                repo.lock(requirePin = true)
                auth.signOut()
                check(auth.signInWithEmailAndPassword(email, password).await().user?.uid == uid)
                repo = AppSecurityRepository(device, uid, store)
                repo.prepare(freshSignIn = true)
                check(repo.state.value.hasPasscode && !repo.state.value.isUnlocked)
            }
            recordSamples("emulator_recovery_excluding_google_ui", 3) {
                // The local fixture supplies a successful confirmation without invoking production OAuth.
                repo.lock()
                pin = nextPin(pin)
                repo.resetPasscodeWithRecovery(answer, pin) {}
                check(repo.state.value.isUnlocked)
            }
            val backup = checkNotNull(store.load(uid))
            val restored = AppSecurityRepository(legacyContext(), uid, store)
            restored.prepare()
            restored.restoreSecurityBackup(key)
            restored.unlockWithPasscode(pin)
            assertTrue(restored.state.value.isUnlocked && backup.ciphertext.isNotEmpty())
        }
    }

    private fun fixturePin() = java.security.SecureRandom().nextInt(1_000_000).toString().padStart(6, '0')
    private fun nextPin(value: String) = ((value.toInt() + 1) % 1_000_000).toString().padStart(6, '0')

    private fun legacyContext(): Context {
        val prefix = UUID.randomUUID().toString()
        return object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("$prefix.$name", mode)
        }
    }

    private fun seedLegacy(device: Context, question: String, encrypted: Boolean = false): SharedPreferences {
        val salt = "security-migration-fixture"
        val answerSalt = if (encrypted) "recovery-migration-fixture" else salt
        fun verifier(value: String, verifierSalt: String): String {
            if (!encrypted) return MessageDigest.getInstance("SHA-256")
                .digest("$verifierSalt:$value".toByteArray()).joinToString("") { "%02x".format(it) }
            val spec = PBEKeySpec(value.toCharArray(), verifierSalt.toByteArray(), 150_000, 256)
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return "pbkdf2:150000:" + bytes.joinToString("") { "%02x".format(it) }
        }
        val preferences = if (encrypted) EncryptedSharedPreferences.create(
            device, "radafiq_security_secure", MasterKey.Builder(device).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        ) else device.getSharedPreferences("radafiq_security", Context.MODE_PRIVATE)
        return preferences.also { legacy ->
            val editor = legacy.edit().putString("passcode_salt", salt)
                .putString("passcode_hash", verifier("782651", salt))
                .putString("recovery_question", question)
                .putString("recovery_answer_hash", verifier("recovery:acorn glacier", answerSalt))
                .putBoolean("lock_enabled", true)
            if (encrypted) editor.putString("recovery_answer_salt", answerSalt)
            check(editor.commit())
        }
    }

    private suspend fun withSecurityEmulators(
        test: suspend (FirebaseAuth, FirebaseFirestore, SecurityBackupStore) -> Unit
    ) {
        val args = InstrumentationRegistry.getArguments()
        val authPort = args.getString("securityAuthPort")?.toIntOrNull()
        val firestorePort = args.getString("securityFirestorePort")?.toIntOrNull()
        assumeTrue("Requires local Auth and Firestore emulators", authPort != null && firestorePort != null)
        // The end-to-end test performs several protected PIN checks and writes on the emulator.
        withTimeout(300_000) {
            val app = FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
                .setApplicationId("1:123456:android:abc123").setApiKey("fake-emulator-key")
                .setProjectId("demo-radafiq").build(), UUID.randomUUID().toString())
            val auth = FirebaseAuth.getInstance(app).apply { useEmulator("10.0.2.2", requireNotNull(authPort)) }
            val db = FirebaseFirestore.getInstance(app).apply { useEmulator("10.0.2.2", requireNotNull(firestorePort)) }
            try {
                test(auth, db, SecurityBackupStore(auth, db))
            } finally {
                auth.signOut()
                db.terminate().await()
                app.delete()
            }
        }
    }

    private suspend fun runAccountRestoreCheck(
        auth: FirebaseAuth, db: FirebaseFirestore, store: SecurityBackupStore, email: String, password: String
    ) {
        val uid = checkNotNull(auth.createUserWithEmailAndPassword(email, password).await().user).uid
        val original = AppSecurityRepository(context, uid, backupStore = store)
        original.prepare()
        assertFalse(original.state.value.isUnlocked)
        original.setPasscode("782651", "Private phrase?", "Acorn GLACIER")
        val recoveryKey = checkNotNull(original.state.value.pendingRecoveryKey)
        original.acknowledgeRecoveryKey()
        original.setLockEnabled(false)
        val ref = db.collection("users").document(uid).collection("androidSecurity").document("backup")
        val backup = ref.get(Source.SERVER).await()
        assertEquals(setOf("revision", "nonce", "ciphertext"), backup.data?.keys)
        assertFalse(backup.data.toString().contains("Acorn"))
        assertFalse(backup.data.toString().contains("782651"))
        assertFalse(backup.data.toString().contains(recoveryKey))
        original.updatePasscode("782651", "645318", "Private phrase?", "NEW recovery answer")
        assertTrue(ref.get(Source.SERVER).await().getString("revision") != backup.getString("revision"))

        auth.signOut()
        assertTrue(runCatching { original.prepare() }.isFailure)
        val otherUid = checkNotNull(auth.signInAnonymously().await().user).uid
        val other = AppSecurityRepository(context, otherUid, backupStore = store)
        other.prepare()
        assertFalse(other.state.value.hasPasscode)
        assertTrue(runCatching { ref.get(Source.SERVER).await() }.isFailure)
        auth.signOut()
        auth.signInWithEmailAndPassword(email, password).await()

        val returning = AppSecurityRepository(context, uid, backupStore = store)
        returning.prepare()
        assertTrue(returning.state.value.hasPasscode)
        assertFalse(returning.state.value.lockEnabled)
        assertFalse(returning.state.value.isUnlocked)
        assertTrue(runCatching { returning.unlockWithPasscode("782651") }.isFailure)
        returning.unlockWithPasscode("645318")
        assertTrue(returning.state.value.isUnlocked)

        // Remove only this disposable emulator account's local cache to simulate a new device.
        context.deleteSharedPreferences("radafiq_security_secure.account.$uid")
        val restored = AppSecurityRepository(context, uid, backupStore = store)
        restored.prepare()
        assertTrue(restored.state.value.needsRecoveryKey)
        assertTrue(runCatching { restored.restoreSecurityBackup(SecurityBackupCipher.generateKey()) }.isFailure)
        restored.restoreSecurityBackup(recoveryKey)
        assertFalse(restored.state.value.isUnlocked)
        assertEquals("Private phrase?", restored.state.value.recoveryQuestion)
        repeat(5) {
            assertTrue(runCatching { restored.unlockWithPasscode("111111") }.isFailure)
        }
        val locked = runCatching { restored.unlockWithPasscode("645318") }.exceptionOrNull()
        assertTrue(locked?.message?.startsWith("Too many attempts") == true)
        var confirmedAccount = false
        restored.resetPasscodeWithRecovery("  new RECOVERY Answer  ", "278391") { confirmedAccount = true }
        assertTrue(confirmedAccount)
        assertTrue(restored.state.value.isUnlocked)
        restored.lock(requirePin = true)
        restored.unlockWithBiometric(restored.biometricAttempt())
        assertFalse(restored.state.value.isUnlocked)
        restored.unlockWithPasscode("278391")
        assertTrue(restored.state.value.isUnlocked)
        assertNotNull(ref.get(Source.SERVER).await().getString("ciphertext"))
    }
}
