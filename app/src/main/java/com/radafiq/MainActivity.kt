package com.radafiq

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.compose.rememberNavController
import com.radafiq.data.auth.CredentialManagerHelper
import com.radafiq.data.auth.LocalIdentityRepository
import com.radafiq.data.backup.BackupJsonSerializer
import com.radafiq.data.backup.DriveBackupRepository
import com.radafiq.data.backup.FileBackupRepository
import com.radafiq.data.models.CardSummary
import com.radafiq.data.models.hasLedgerActivity
import com.radafiq.data.profile.UserProfileRepository
import com.radafiq.data.security.AppSecurityRepository
import com.radafiq.data.security.RecoveryKeyVault
import com.radafiq.data.security.SecurityFlowException
import com.radafiq.data.settings.AppSettingsRepository
import com.radafiq.security.BiometricAuthManager
import com.radafiq.ui.AccountDetailScreen
import com.radafiq.ui.OperationConfirmation
import com.radafiq.ui.AddPaymentScreen
import com.radafiq.ui.AddTransactionScreen
import com.radafiq.ui.AppLockScreen
import com.radafiq.ui.ChangePasscodeScreen
import com.radafiq.ui.CustomerDetailScreen
import com.radafiq.ui.CustomerSavingsScreen
import com.radafiq.ui.RadafiqBackground
import com.radafiq.ui.RadafiqTheme
import com.radafiq.ui.applyRadafiqAppearance
import com.radafiq.ui.DashboardScreen
import com.radafiq.ui.ProfileSetupScreen
import com.radafiq.ui.SecuritySetupScreen
import com.radafiq.ui.SettingsScreen
import com.radafiq.ui.ActivityLogScreen
import com.radafiq.ui.ShimmerLoadingScreen
import com.radafiq.ui.RecoveryKeyDialog
import com.radafiq.ui.RestoreSecurityScreen
import com.radafiq.ui.SecurityUnavailableScreen
import com.radafiq.ui.VerifyRecoveryKeyAccessDialog
import com.radafiq.viewmodel.MainViewModel
import com.radafiq.data.ConnectivityMonitor
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Source
import com.radafiq.reminders.DueReminderScheduler
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class MainActivity : FragmentActivity() {
    private enum class DriveAction(val label: String, val progress: String) {
        BACKUP("backup", "Preparing Drive backup…"),
        RESTORE("restore", "Downloading from Google Drive…")
    }

    private var externalDocumentFlowInProgress = false
    private val settingsRepository by lazy { AppSettingsRepository(applicationContext) }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(false)
        }
        enableEdgeToEdge()
        window.applyRadafiqAppearance(settingsRepository.settings.value.themeMode)

        setContent {
            AppRoot()
        }
    }

    @Composable
    private fun AppRoot() {
        val auth = remember { FirebaseAuth.getInstance() }
        val initialUid = remember { auth.currentUser?.uid }
        var authUid by remember { mutableStateOf(initialUid) }
        var signInSequence by remember { mutableStateOf(0) }
        var profileGoogleSignInInProgress by remember { mutableStateOf(false) }
        DisposableEffect(auth) {
            val listener = FirebaseAuth.AuthStateListener {
                // The explicit sign-in handler publishes the account with its fresh-sign-in gate.
                if (!profileGoogleSignInInProgress) authUid = it.currentUser?.uid
            }
            auth.addAuthStateListener(listener)
            onDispose { auth.removeAuthStateListener(listener) }
        }
        val mainViewModel: MainViewModel = viewModel()
        val securityRepository = remember(authUid, signInSequence, mainViewModel) {
            AppSecurityRepository(applicationContext, authUid, onBackupUpdated = mainViewModel::queueDriveSecurityBackup)
        }
        val recoveryKeyVault = remember(authUid) { authUid?.let(::RecoveryKeyVault) }
        var securityReady by remember(securityRepository) { mutableStateOf(false) }
        var securityUnavailable by remember(securityRepository) { mutableStateOf(false) }
        var retrySecurity by remember(securityRepository) { mutableStateOf(0) }
        var migratingPreviousPin by remember(securityRepository) { mutableStateOf(false) }
        LaunchedEffect(securityRepository, retrySecurity) {
            if (authUid != null) {
                securityReady = false
                securityUnavailable = false
                try {
                    withTimeout(20_000L) { securityRepository.prepare(freshSignIn = signInSequence > 0) }
                    securityReady = true
                    securityRepository.observeSecurityChanges()
                } catch (_: TimeoutCancellationException) {
                    securityUnavailable = true
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    securityUnavailable = true
                }
            }
        }
        val profileRepository = remember { UserProfileRepository() }
        val fileBackupRepository = remember { FileBackupRepository(applicationContext) }
        val biometricAuthManager = remember { BiometricAuthManager() }
        val navController = key(authUid, signInSequence) { rememberNavController() }
        val activityContext = LocalContext.current

        // Back up changed ledger data after Firestore confirms it.
        LaunchedEffect(mainViewModel) {
            mainViewModel.initAutoBackup(
                context = applicationContext,
                profileRepo = profileRepository,
                settingsRepo = settingsRepository
            )
        }
        val coroutineScope = rememberCoroutineScope()

        val settingsState by settingsRepository.settings.collectAsState()
        val securityState by securityRepository.state.collectAsState()
        val profileState by profileRepository.state.collectAsState()
        val cards by mainViewModel.cards.collectAsState()
        val reminderScheduler = remember { DueReminderScheduler(applicationContext) }
        var reminderPermissionRequested by rememberSaveable { mutableStateOf(false) }
        val reminderOwner = FirebaseAuth.getInstance().currentUser?.uid
        val dueReminders = cards.filter { it.remindersEnabled && it.dueDate.isNotBlank() }
        LaunchedEffect(reminderOwner, dueReminders) {
            if (reminderOwner == null || dueReminders.isEmpty()) return@LaunchedEffect
            if (!reminderPermissionRequested) {
                reminderPermissionRequested = true
                requestNotificationPermissionIfNeeded()
            }
            dueReminders.forEach { reminderScheduler.schedule(reminderOwner, it.id, it.dueDate) }
        }

        // Connectivity monitor for offline banner
        val connectivityMonitor = remember { ConnectivityMonitor(applicationContext) }
        val isOnline by connectivityMonitor.isOnline.collectAsState(initial = true)

        var backupStatusMessage by rememberSaveable { mutableStateOf("") }
        var backupOperationInProgress by rememberSaveable { mutableStateOf(false) }
        var signOutInProgress by remember { mutableStateOf(false) }
        val onLock: () -> Unit = { securityRepository.lock() }
        val onLogout: () -> Unit = {
            if (!signOutInProgress) {
                signOutInProgress = true
                securityRepository.lock(requirePin = true)
                coroutineScope.launch {
                    try {
                        auth.currentUser?.uid?.let(reminderScheduler::cancelForUser)
                        profileRepository.signOut()
                        LocalIdentityRepository.resetIdentity(applicationContext)
                        settingsRepository.reloadForCurrentUser()
                        mainViewModel.reinitialize()
                        profileRepository.observeCurrentUserProfile()
                        CredentialManagerHelper.clearGoogleSession(activityContext)
                    } finally {
                        signOutInProgress = false
                    }
                }
            }
        }

        // Google Drive backup state
        var driveStatusMessage by rememberSaveable { mutableStateOf("") }
        var driveWorkInProgress by remember { mutableStateOf(false) }
        var pendingDriveAction by rememberSaveable { mutableStateOf<DriveAction?>(null) }
        var pendingDriveUserId by rememberSaveable { mutableStateOf<String?>(null) }
        val driveOperationInProgress = driveWorkInProgress || pendingDriveAction != null
        val driveBackupRepository = remember { DriveBackupRepository() }

        var profileSaveInProgress by remember { mutableStateOf(false) }
        var profileStatusError by rememberSaveable { mutableStateOf("") }

        suspend fun signInWithGoogle() {
            if (profileGoogleSignInInProgress || profileSaveInProgress) return
            profileGoogleSignInInProgress = true
            profileStatusError = ""
            try {
                val signInResult = CredentialManagerHelper.signIn(activityContext).getOrThrow()
                val uid = checkNotNull(signInResult.firebaseUid?.takeIf { it.isNotBlank() }) {
                    "Google sign-in could not connect to Firebase."
                }
                securityRepository.lock(requirePin = true)
                authUid = uid
                signInSequence++
                mainViewModel.reinitialize()
                profileRepository.observeCurrentUserProfile()
                withContext(Dispatchers.IO) { settingsRepository.reloadForCurrentUser() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) {
                // The account picker was dismissed.
            } catch (_: Exception) {
                profileStatusError = "Google sign-in failed. Check your connection and try again."
            } finally {
                authUid = auth.currentUser?.uid
                profileGoogleSignInInProgress = false
            }
        }

        fun saveProfile(
            displayName: String,
            businessName: String,
            email: String,
            photoUrl: String,
            onSaved: () -> Unit = {}
        ) {
            if (profileSaveInProgress || profileGoogleSignInInProgress) return
            profileSaveInProgress = true
            profileStatusError = ""
            coroutineScope.launch {
                try {
                    profileRepository.saveProfile(displayName, businessName, email, photoUrl)
                    onSaved()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("MainActivity", "Profile save failed", e)
                    profileStatusError = "Could not save your profile. Check your connection and try again."
                } finally {
                    profileSaveInProgress = false
                }
            }
        }

        val lockedAccountIds = remember(cards) {
            cards.filter(CardSummary::hasLedgerActivity).mapTo(linkedSetOf()) { it.id }
        }

        fun extractNestedMap(value: Any?): Map<String, Any?> {
            return (value as? Map<*, *>)?.entries
                ?.associate { entry -> entry.key.toString() to entry.value }
                .orEmpty()
        }

        fun defaultBackupFileName(): String {
            val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
            return "radafiq_backup_$timestamp.json"
        }

        suspend fun restoreBackupJson(backupJson: String) {
            val userId = LocalIdentityRepository.userId()
            val payload = withContext(Dispatchers.IO) { BackupJsonSerializer.fromJson(backupJson) }
            check(LocalIdentityRepository.userId() == userId) { "The signed-in account changed." }
            mainViewModel.restoreBackup(payload)
            check(LocalIdentityRepository.userId() == userId) { "The signed-in account changed." }
            settingsRepository.restoreSettings(extractNestedMap(payload.settings["app"]))
        }

        fun exportBackupToFile(uri: Uri) {
            val userId = FirebaseAuth.getInstance().currentUser?.uid ?: return
            coroutineScope.launch {
                backupOperationInProgress = true
                backupStatusMessage = "Exporting backup..."
                try {
                    backupStatusMessage = runCatching {
                        withContext(Dispatchers.IO) {
                            val backupPayload = mainViewModel.exportBackup(
                                profile = profileRepository.exportProfileMap(Source.SERVER),
                                settings = mapOf(
                                    "app" to settingsRepository.exportSettings()
                                )
                            )
                            val backupJson = BackupJsonSerializer.toJson(backupPayload)
                            check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
                                "The signed-in account changed."
                            }
                            fileBackupRepository.writeBackup(uri, backupJson).getOrThrow()
                        }
                        "Backup exported to file."
                    }.getOrElse { throwable ->
                        "Backup export failed: ${throwable.localizedMessage ?: "unknown error"}"
                    }
                } finally {
                    backupOperationInProgress = false
                }
            }
        }

        fun importBackupFromFile(uri: Uri) {
            val userId = FirebaseAuth.getInstance().currentUser?.uid ?: return
            coroutineScope.launch {
                backupOperationInProgress = true
                backupStatusMessage = "Importing backup..."
                try {
                    backupStatusMessage = runCatching {
                        val backupJson = fileBackupRepository.readBackup(uri).getOrThrow()
                        check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
                            "The signed-in account changed."
                        }
                        restoreBackupJson(backupJson)
                        "Backup restored from file."
                    }.getOrElse { throwable ->
                        "Backup import failed: ${throwable.localizedMessage ?: "unknown error"}"
                    }
                } finally {
                    backupOperationInProgress = false
                }
            }
        }

        // â”€â”€ Google Drive helpers â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

        suspend fun performDriveAction(action: DriveAction, userId: String, token: String) {
            mainViewModel.withDriveOperation(action.progress) {
                check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
                    "The signed-in account changed. Start the Drive operation again."
                }
                driveStatusMessage = action.progress
                when (action) {
                    DriveAction.BACKUP -> {
                        withTimeout(60_000L) {
                            val json = withContext(Dispatchers.IO) {
                                mainViewModel.encodeDriveBackup(userId) {
                                    mainViewModel.exportBackup(
                                        profile = profileRepository.exportProfileMap(Source.SERVER),
                                        settings = mapOf("app" to settingsRepository.exportSettings()),
                                        source = Source.SERVER
                                    )
                                }
                            }
                            driveStatusMessage = "Uploading to Google Drive…"
                            mainViewModel.updateDriveOperationMessage(driveStatusMessage)
                            withContext(Dispatchers.IO) {
                                check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
                                    "The signed-in account changed."
                                }
                                driveBackupRepository.uploadBackup(token, json).getOrThrow()
                            }
                        }
                        check(auth.currentUser?.uid == userId) { "The signed-in account changed." }
                        mainViewModel.recordDriveBackupCompleted()
                        driveStatusMessage = "Backup uploaded to Google Drive."
                    }
                    DriveAction.RESTORE -> {
                        val json = withTimeout(60_000L) {
                            withContext(Dispatchers.IO) {
                                driveBackupRepository.downloadLatestBackup(token).getOrThrow()
                            }
                        }
                        check(FirebaseAuth.getInstance().currentUser?.uid == userId) {
                            "The signed-in account changed."
                        }
                        driveStatusMessage = "Applying restored data…"
                        mainViewModel.updateDriveOperationMessage(driveStatusMessage)
                        restoreBackupJson(json)
                        mainViewModel.recordDriveRestoreCompleted()
                        driveStatusMessage = "Backup restored from Google Drive."
                    }
                }
            }
        }

        fun runDriveWork(action: DriveAction, work: suspend () -> Unit) {
            driveWorkInProgress = true
            coroutineScope.launch {
                try {
                    work()
                } catch (_: TimeoutCancellationException) {
                    driveStatusMessage = "Drive ${action.label} timed out. Try again."
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiException) {
                    driveStatusMessage = when (e.statusCode) {
                        CommonStatusCodes.NETWORK_ERROR -> "Drive access failed. Check your connection and try again."
                        CommonStatusCodes.DEVELOPER_ERROR -> "Drive access failed for this app build. Check its Google OAuth registration."
                        else -> "Drive access failed. Check your Google account on this device and try again."
                    }
                } catch (e: Exception) {
                    driveStatusMessage = "Drive ${action.label} failed. ${e.localizedMessage ?: "Try again."}"
                } finally {
                    driveWorkInProgress = false
                }
            }
        }

        val driveConsentLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            val action = pendingDriveAction
            val userId = pendingDriveUserId
            pendingDriveAction = null
            pendingDriveUserId = null
            if (action != null && userId != null) {
                if (result.resultCode != RESULT_OK) {
                    driveStatusMessage = "Drive access was cancelled. Tap again to grant access."
                } else {
                    runDriveWork(action) {
                        val authorization = CredentialManagerHelper.readDriveAccessResult(activityContext, result.data)
                        val token = CredentialManagerHelper.driveToken(authorization)
                        if (token == null) {
                            driveStatusMessage = "Drive permission was declined. Try again to grant access."
                        } else {
                            performDriveAction(action, userId, token)
                        }
                    }
                }
            }
        }

        fun launchDriveAction(action: DriveAction) {
            if (driveWorkInProgress || pendingDriveAction != null) return
            if (!isOnline) {
                driveStatusMessage = "Connect to the internet to use Google Drive."
                return
            }
            val user = FirebaseAuth.getInstance().currentUser
            val email = user?.email
            if (user == null || email.isNullOrBlank()) {
                driveStatusMessage = "Sign in with Google from Edit profile to use Drive backups."
                return
            }
            driveStatusMessage = "Checking Drive access…"
            runDriveWork(action) {
                val authorization = withTimeout(30_000L) {
                    CredentialManagerHelper.requestDriveAccess(activityContext, email)
                }
                val resolution = authorization.pendingIntent
                val token = CredentialManagerHelper.driveToken(authorization)
                when {
                    resolution != null -> {
                        pendingDriveAction = action
                        pendingDriveUserId = user.uid
                        driveStatusMessage = "Waiting for Google Drive permission…"
                        try {
                            driveConsentLauncher.launch(IntentSenderRequest.Builder(resolution.intentSender).build())
                        } catch (e: Exception) {
                            pendingDriveAction = null
                            pendingDriveUserId = null
                            throw e
                        }
                    }
                    token != null -> performDriveAction(action, user.uid, token)
                    else -> driveStatusMessage = "Drive permission was declined. Try again to grant access."
                }
            }
        }

        val exportBackupLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            externalDocumentFlowInProgress = false
            if (uri != null) {
                exportBackupToFile(uri)
            } else {
                backupStatusMessage = "Backup export cancelled."
            }
        }

        val importConfirmation = remember { OperationConfirmation() }
        val importBackupLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            externalDocumentFlowInProgress = false
            if (uri != null) {
                backupStatusMessage = ""
                importConfirmation.request(
                    "Import backup file?",
                    "This file can replace matching ledger records, your profile, and app settings.",
                    "Import backup",
                    destructive = true
                ) { importBackupFromFile(uri) }
            } else {
                backupStatusMessage = "Backup import cancelled."
            }
        }

        LaunchedEffect(Unit) {
            profileRepository.observeCurrentUserProfile()
        }

        DisposableEffect(
            securityRepository,
            securityState.lockEnabled,
            securityState.hasPasscode
        ) {
            var stopTimestamp = 0L

            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        // Record when app went to background
                        stopTimestamp = SystemClock.elapsedRealtime()
                    }
                    Lifecycle.Event.ON_START -> {
                        // App came back â€” lock if it was backgrounded for more than 1.5 minutes.
                        // This covers: device lock/sleep, home button, recent apps, app killed.
                        // It does NOT fire on in-app navigation (tab switches, screen changes).
                        val elapsed = SystemClock.elapsedRealtime() - stopTimestamp
                        if (
                            stopTimestamp > 0 &&
                            elapsed > 90_000L && // 1.5 minutes inactivity threshold
                            securityState.lockEnabled &&
                            securityState.hasPasscode &&
                            !externalDocumentFlowInProgress
                        ) {
                            securityRepository.lock()
                        }
                        stopTimestamp = 0L
                    }
                    else -> {}
                }
            }

            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
            }
        }

        val profile = profileState.profile
        val googleUser = FirebaseAuth.getInstance().currentUser
            ?.takeIf { user -> user.providerData.any { it.providerId == "google.com" } }
        val editableProfile = profile?.let { current ->
            if (current.isProfileComplete || googleUser?.uid != current.uid) current
            else current.copy(
                displayName = current.displayName.ifBlank { googleUser.displayName.orEmpty() },
                email = current.email.ifBlank { googleUser.email.orEmpty() },
                photoUrl = current.photoUrl.ifBlank { googleUser.photoUrl?.toString().orEmpty() }
            )
        }
        val needsProfileSetup = authUid == null || profile?.uid != authUid || profile?.isProfileComplete != true
        val needsSecuritySetup = !securityState.hasPasscode || securityState.needsRecoverySetup
        val requiresUnlock = securityState.hasPasscode && !securityState.isUnlocked
        val canOpenHome = !signOutInProgress && !profileGoogleSignInInProgress && !profileState.isLoading &&
            !needsProfileSetup && securityReady && !securityUnavailable && !needsSecuritySetup && !requiresUnlock &&
            !securityState.needsRecoveryKey && securityState.pendingRecoveryKey == null
        LaunchedEffect(canOpenHome, securityRepository) {
            if (canOpenHome) mainViewModel.openLedger()
        }

        // Snackbar state for showing transient messages
        val snackbarHostState = remember { SnackbarHostState() }
        LaunchedEffect(mainViewModel) {
            mainViewModel.ledgerErrors.collect { snackbarHostState.showSnackbar(it) }
        }

        // Function to show snackbar messages
        val showSnackbar = { message: String ->
            coroutineScope.launch {
                snackbarHostState.showSnackbar(message = message)
            }
        }

        var settingsBiometricPrompt by remember { mutableStateOf<BiometricPrompt?>(null) }
        DisposableEffect(Unit) {
            onDispose {
                val prompt = settingsBiometricPrompt
                settingsBiometricPrompt = null
                prompt?.cancelAuthentication()
            }
        }

        fun changeBiometricUnlock(enabled: Boolean) {
            val security = securityRepository.state.value
            if (
                settingsBiometricPrompt != null || !security.hasPasscode || !security.isUnlocked ||
                security.biometricEnabled == enabled
            ) return
            if (!biometricAuthManager.canAuthenticate(this@MainActivity, allowDeviceCredential = false)) {
                showSnackbar("A device biometric is required. Check fingerprint enrollment in Android Settings.")
                return
            }
            val userId = LocalIdentityRepository.userId(applicationContext)
            settingsBiometricPrompt = biometricAuthManager.authenticate(
                activity = this@MainActivity,
                title = if (enabled) "Turn on biometric unlock" else "Turn off biometric unlock",
                subtitle = "Confirm this change with your device biometrics.",
                allowDeviceCredential = false,
                onSuccess = {
                    if (settingsBiometricPrompt != null) {
                        settingsBiometricPrompt = null
                        val current = securityRepository.state.value
                        if (
                            LocalIdentityRepository.userId(applicationContext) == userId &&
                            current.hasPasscode && current.isUnlocked &&
                            current.biometricEnabled == security.biometricEnabled
                        ) {
                            securityRepository.setBiometricEnabled(enabled)
                        }
                    }
                },
                onFailure = { message ->
                    if (settingsBiometricPrompt != null) {
                        settingsBiometricPrompt = null
                        showSnackbar(message)
                    }
                }
            )
        }

        RadafiqTheme(themeMode = settingsState.themeMode) {
            if (canOpenHome) {
                importConfirmation.Dialog()
            }
            Scaffold(
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState
                    )
                }
            ) { padding ->
                // Persistent offline banner at the top
                if (!isOnline) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.error)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "You're offline. Some features may be unavailable.",
                            color = MaterialTheme.colorScheme.onError,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                val screenKey = when {
                    signOutInProgress || profileGoogleSignInInProgress -> "loading"
                    authUid == null -> "profileSetup"
                    securityUnavailable || securityState.needsCloudRetry -> "securityUnavailable"
                    !securityReady || securityState.verifyingCloudChange -> "loading"
                    securityState.needsRecoveryKey -> "restoreSecurity"
                    requiresUnlock -> "lock"
                    securityState.pendingRecoveryKey != null -> "saveRecoveryKey"
                    profileState.isLoading -> "loading"
                    needsProfileSetup -> "profileSetup"
                    securityState.hasLegacyPin && migratingPreviousPin -> "migratePreviousPin"
                    needsSecuritySetup -> "securitySetup"
                    else -> "main"
                }

                key(screenKey) {
                    when (screenKey) {
                        "loading" -> {
                            RadafiqBackground {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(padding)
                                        .consumeWindowInsets(insets = WindowInsets.systemBars),
                                    contentAlignment = Alignment.Center
                                ) {
                                    ShimmerLoadingScreen()
                                }
                            }
                        }

                "profileSetup" -> {
                    ProfileSetupScreen(
                        profile = editableProfile,
                        onSave = { displayName, businessName, email, photoUrl ->
                            saveProfile(displayName, businessName, email, photoUrl)
                        },
                        onSignInWithGoogle = { coroutineScope.launch { signInWithGoogle() } },
                        googleAccountEmail = googleUser?.email,
                        canSaveProfile = FirebaseAuth.getInstance().currentUser != null,
                        googleSignInInProgress = profileGoogleSignInInProgress,
                        statusErrorMessage = profileStatusError,
                        profileSaveInProgress = profileSaveInProgress
                    )
                }

                "securityUnavailable" -> SecurityUnavailableScreen(
                    onRetry = { retrySecurity++ }, onLogout = onLogout
                )

                "restoreSecurity" -> RestoreSecurityScreen(
                    onRestore = securityRepository::restoreSecurityBackup,
                    onChooseSavedKey = { checkNotNull(recoveryKeyVault).restore(this@MainActivity) },
                    onRestoreDriveCopy = { key ->
                        val user = checkNotNull(auth.currentUser?.takeIf { it.uid == authUid })
                        val token = CredentialManagerHelper.fetchDriveToken(activityContext, user.email)
                            ?: throw SecurityFlowException("Drive access is unavailable. You can still restore from the cloud backup.")
                        val copy = withContext(Dispatchers.IO) {
                            val json = driveBackupRepository.downloadLatestBackup(token).getOrThrow()
                            BackupJsonSerializer.readDriveSecurity(json)
                        } ?: throw SecurityFlowException("No app-lock copy was found in this Drive backup. Use the cloud backup.")
                        securityRepository.restoreDriveSecurityBackup(key, copy)
                    },
                    onLogout = onLogout
                )

                "saveRecoveryKey" -> {
                    RadafiqBackground { Box(Modifier.fillMaxSize()) }
                    securityState.pendingRecoveryKey?.let { recoveryKey ->
                        RecoveryKeyDialog(recoveryKey, securityRepository::acknowledgeRecoveryKey, initial = true) {
                            checkNotNull(recoveryKeyVault).save(this@MainActivity, it)
                        }
                    }
                }

                "securitySetup" -> SecuritySetupScreen(
                    onLogout = onLogout,
                    onUsePreviousPin = if (securityState.hasLegacyPin) {{ migratingPreviousPin = true }} else null,
                    onSave = securityRepository::setPasscode
                )

                "migratePreviousPin" -> AppLockScreen(
                    biometricAvailable = false,
                    biometricEnabled = false,
                    recoveryQuestion = securityState.legacyRecoveryQuestion.orEmpty(),
                    errorMessage = "",
                    onUnlockWithPasscode = securityRepository::migrateLegacyPin,
                    onUnlockWithBiometric = null,
                    onLogout = onLogout,
                    onCancelMigration = { migratingPreviousPin = false },
                    onResetWithRecovery = if (securityState.legacyRecoveryQuestion != null) {
                        { answer, newPasscode ->
                            securityRepository.migrateLegacyRecovery(answer, newPasscode) {
                                CredentialManagerHelper.reauthenticate(activityContext, checkNotNull(authUid))
                            }
                        }
                    } else null
                )

                "lock" -> {
                    val lockOwner = authUid
                    var lockErrorMessage by remember(securityRepository) { mutableStateOf("") }
                    val biometricAvailable = remember(securityRepository) {
                        biometricAuthManager.canAuthenticate(this@MainActivity, allowDeviceCredential = false)
                    }
                    var lockPrompt by remember(securityRepository) { mutableStateOf<BiometricPrompt?>(null) }
                    DisposableEffect(securityRepository) {
                        onDispose {
                            val prompt = lockPrompt
                            lockPrompt = null
                            prompt?.cancelAuthentication()
                        }
                    }
                    AppLockScreen(
                        biometricAvailable = biometricAvailable,
                        biometricEnabled = securityState.biometricEnabled,
                        recoveryQuestion = securityState.recoveryQuestion,
                        errorMessage = lockErrorMessage,
                        onUnlockWithPasscode = securityRepository::unlockWithPasscode,
                        onUnlockWithBiometric = if (securityState.biometricEnabled && biometricAvailable) {
                            {
                                lockErrorMessage = ""
                                val biometricAttempt = securityRepository.biometricAttempt()
                                lockPrompt = biometricAuthManager.authenticate(
                                    activity = this@MainActivity,
                                    title = "Unlock Radafiq",
                                    subtitle = "Verify with your device biometrics.",
                                    allowDeviceCredential = false,
                                    onSuccess = {
                                        if (lockPrompt != null && auth.currentUser?.uid == lockOwner) {
                                            lockPrompt = null
                                            securityRepository.unlockWithBiometric(biometricAttempt)
                                        }
                                    },
                                    onFailure = { message ->
                                        if (lockPrompt != null) {
                                            lockPrompt = null
                                            lockErrorMessage = message
                                        }
                                    }
                                )
                            }
                        } else null,
                        onLogout = onLogout,
                        onResetWithRecovery = if (securityState.hasRecoveryQuestion) {
                            { answer, newPasscode ->
                                securityRepository.resetPasscodeWithRecovery(answer, newPasscode) {
                                    CredentialManagerHelper.reauthenticate(activityContext, checkNotNull(authUid))
                                }
                            }
                        } else null
                    )
                }

                "main" -> {
                    NavHost(navController = navController, startDestination = "dashboard") {
                        composable(
                            "dashboard",
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) {
                            DashboardScreen(
                                navController = navController,
                                isOnline = isOnline,
                                selectedAccountIds = settingsState.selectedAccountIds,
                                profileName = profile?.displayName.orEmpty(),
                                vm = mainViewModel,
                                settingsState = settingsState,
                                profile = profile,
                                securityState = securityState,
                                lockedAccountIds = lockedAccountIds,
                                backupStatusMessage = backupStatusMessage,
                                isBackupOperationInProgress = backupOperationInProgress,
                                lastDriveBackupTime = settingsState.lastDriveBackupTime,
                                lastDriveRestoreTime = settingsState.lastDriveRestoreTime,
                                onThemeModeSelected = settingsRepository::setThemeMode,
                                onAccountSelectionChanged = settingsRepository::setAccountSelected,
                                onLockEnabledChanged = securityRepository::setLockEnabled,
                                onBiometricEnabledChanged = ::changeBiometricUnlock,
                                onEditProfile = { navController.navigate("profile") },
                                onOpenSecuritySetup = { navController.navigate("securitySetup") },
                                onOpenActivityLog = { navController.navigate("activityLog") },
                                onBackupToDrive = {
                                    backupStatusMessage = "Choose where to save your backup."
                                    externalDocumentFlowInProgress = true
                                    runCatching {
                                        exportBackupLauncher.launch(defaultBackupFileName())
                                    }.onFailure { throwable ->
                                        externalDocumentFlowInProgress = false
                                        backupStatusMessage = "Unable to open export dialog: ${throwable.localizedMessage ?: "unknown error"}"
                                    }
                                },
                                onRestoreFromDrive = {
                                    backupStatusMessage = "Select a backup file to import."
                                    externalDocumentFlowInProgress = true
                                    runCatching {
                                        importBackupLauncher.launch(
                                            arrayOf(
                                                "application/json",
                                                "application/octet-stream",
                                                "text/plain",
                                                "*/*"
                                            )
                                        )
                                    }.onFailure { throwable ->
                                        externalDocumentFlowInProgress = false
                                        backupStatusMessage = "Unable to open import dialog: ${throwable.localizedMessage ?: "unknown error"}"
                                    }
                                },
                                onDriveBackup = { launchDriveAction(DriveAction.BACKUP) },
                                onDriveRestore = { launchDriveAction(DriveAction.RESTORE) },
                                isDriveOperationInProgress = driveOperationInProgress,
                                driveBackupStatusMessage = driveStatusMessage,
                                onLogout = onLogout,
                                onLock = onLock,
                                onOpenCustomer = { customerId ->
                                    navController.navigate("customerDetail/$customerId")
                                },
                                onOpenAccount = { accountId ->
                                    navController.navigate("accountDetail/$accountId")
                                }
                            )
                        }

                        composable(
                            "addTransaction",
                            enterTransition = { fadeIn(tween(300)) + slideInVertically(tween(300)) { it } },
                            exitTransition = { fadeOut(tween(200)) + slideOutVertically(tween(200)) { it } },
                            popEnterTransition = { fadeIn(tween(300)) + slideInVertically(tween(300)) { -it } },
                            popExitTransition = { fadeOut(tween(200)) + slideOutVertically(tween(200)) { -it } }
                        ) {
                            AddTransactionScreen(
                                onNavigateBack = { navController.popBackStack() },
                                onCustomerAdded = { customerId ->
                                    navController.navigate("customerDetail/$customerId") {
                                        popUpTo("addTransaction") { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(
                            "addPayment",
                            enterTransition = { fadeIn(tween(300)) + slideInVertically(tween(300)) { it } },
                            exitTransition = { fadeOut(tween(200)) + slideOutVertically(tween(200)) { it } },
                            popEnterTransition = { fadeIn(tween(300)) + slideInVertically(tween(300)) { -it } },
                            popExitTransition = { fadeOut(tween(200)) + slideOutVertically(tween(200)) { -it } }
                        ) {
                            AddPaymentScreen(
                                selectedAccountIds = settingsState.selectedAccountIds,
                                vm = mainViewModel,
                                onNavigateBack = { navController.popBackStack() },
                            )
                        }

                        composable(
                            "customerDetail/{customerId}?transactionId={transactionId}",
                            arguments = listOf(navArgument("transactionId") { defaultValue = "" }),
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) { backStackEntry ->
                            val customerId = backStackEntry.arguments?.getString("customerId").orEmpty()
                            CustomerDetailScreen(
                                customerId = customerId,
                                focusedTransactionId = backStackEntry.arguments?.getString("transactionId").orEmpty(),
                                selectedAccountIds = settingsState.selectedAccountIds,
                                vm = mainViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenSavings = { id -> navController.navigate("customerSavings/$id") },
                                snackbarHostState = snackbarHostState
                            )
                        }

                        composable(
                            "customerSavings/{customerId}",
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) { backStackEntry ->
                            val customerId = backStackEntry.arguments?.getString("customerId").orEmpty()
                            CustomerSavingsScreen(
                                customerId = customerId,
                                vm = mainViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(
                            "accountDetail/{accountId}",
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) { backStackEntry ->
                            val accountId = backStackEntry.arguments?.getString("accountId").orEmpty()
                            AccountDetailScreen(
                                accountId = accountId,
                                vm = mainViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenCustomer = { customerId ->
                                    navController.navigate("customerDetail/$customerId")
                                }
                            )
                        }

                        composable(
                            "profile",
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) {
                            ProfileSetupScreen(
                                profile = editableProfile,
                                onSave = { displayName, businessName, email, photoUrl ->
                                    saveProfile(displayName, businessName, email, photoUrl) {
                                        navController.popBackStack()
                                    }
                                },
                                onSignInWithGoogle = { coroutineScope.launch { signInWithGoogle() } },
                                googleAccountEmail = googleUser?.email,
                                canSaveProfile = FirebaseAuth.getInstance().currentUser != null,
                                googleSignInInProgress = profileGoogleSignInInProgress,
                                statusErrorMessage = profileStatusError,
                                profileSaveInProgress = profileSaveInProgress
                            )
                        }

                        composable(
                            "securitySetup",
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) {
                            var confirmingRecoveryKey by remember { mutableStateOf(false) }
                            var revealedKey by remember { mutableStateOf<String?>(null) }
                            ChangePasscodeScreen(
                                currentRecoveryQuestion = securityState.recoveryQuestion,
                                onShowRecoveryKey = { confirmingRecoveryKey = true },
                                onSave = { current, newPasscode, question, answer ->
                                    securityRepository.updatePasscode(current, newPasscode, question, answer)
                                    navController.popBackStack()
                                }
                            )
                            if (confirmingRecoveryKey) {
                                VerifyRecoveryKeyAccessDialog(
                                    onVerify = { pin ->
                                        revealedKey = securityRepository.revealRecoveryKey(pin)
                                        confirmingRecoveryKey = false
                                    },
                                    onDismiss = { confirmingRecoveryKey = false }
                                )
                            }
                            revealedKey?.let { key ->
                                RecoveryKeyDialog(key, onConfirm = { revealedKey = null }, initial = false) {
                                    checkNotNull(recoveryKeyVault).save(this@MainActivity, it)
                                }
                            }
                        }

                        composable("activityLog") {
                            ActivityLogScreen(
                                vm = mainViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenTransaction = { customerId, transactionId ->
                                    navController.navigate("customerDetail/${Uri.encode(customerId)}?transactionId=${Uri.encode(transactionId)}")
                                }
                            )
                        }

                        composable(
                            "settings",
                            enterTransition = { fadeIn(tween(300)) },
                            exitTransition = { fadeOut(tween(200)) },
                            popEnterTransition = { fadeIn(tween(300)) },
                            popExitTransition = { fadeOut(tween(200)) }
                        ) {
                            SettingsScreen(
                                settingsState = settingsState,
                                profile = profile,
                                securityState = securityState,
                                lockedAccountIds = lockedAccountIds,
                                backupStatusMessage = backupStatusMessage,
                                isBackupOperationInProgress = backupOperationInProgress,
                                lastDriveBackupTime = settingsState.lastDriveBackupTime,
                                lastDriveRestoreTime = settingsState.lastDriveRestoreTime,
                                onThemeModeSelected = settingsRepository::setThemeMode,
                                onAccountSelectionChanged = settingsRepository::setAccountSelected,
                                onLockEnabledChanged = securityRepository::setLockEnabled,
                                onBiometricEnabledChanged = ::changeBiometricUnlock,
                                onEditProfile = { navController.navigate("profile") },
                                onOpenSecuritySetup = { navController.navigate("securitySetup") },
                                onOpenActivityLog = { navController.navigate("activityLog") },
                                onBackupToDrive = {
                                    backupStatusMessage = "Choose where to save your backup."
                                    externalDocumentFlowInProgress = true
                                    runCatching {
                                        exportBackupLauncher.launch(defaultBackupFileName())
                                    }.onFailure { throwable ->
                                        externalDocumentFlowInProgress = false
                                        backupStatusMessage = "Unable to open export dialog: ${throwable.localizedMessage ?: "unknown error"}"
                                    }
                                },
                                onRestoreFromDrive = {
                                    backupStatusMessage = "Select a backup file to import."
                                    externalDocumentFlowInProgress = true
                                    runCatching {
                                        importBackupLauncher.launch(
                                            arrayOf(
                                                "application/json",
                                                "application/octet-stream",
                                                "text/plain",
                                                "*/*"
                                            )
                                        )
                                    }.onFailure { throwable ->
                                        externalDocumentFlowInProgress = false
                                        backupStatusMessage = "Unable to open import dialog: ${throwable.localizedMessage ?: "unknown error"}"
                                    }
                                },
                                onDriveBackup = { launchDriveAction(DriveAction.BACKUP) },
                                onDriveRestore = { launchDriveAction(DriveAction.RESTORE) },
                                isDriveOperationInProgress = driveOperationInProgress,
                                driveBackupStatusMessage = driveStatusMessage,
                                onLogout = onLogout,
                                onLock = onLock
                            ) {
                                navController.popBackStack("dashboard", false)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

// hasLedgerActivity is defined as an extension on CardSummary in Models.kt
