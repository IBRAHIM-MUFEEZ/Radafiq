package com.radafiq.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.radafiq.data.profile.UserProfile
import com.radafiq.data.security.AppSecurityState
import com.radafiq.data.settings.AppSettingsState
import com.radafiq.data.settings.AppThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    settingsState: AppSettingsState,
    profile: UserProfile?,
    securityState: AppSecurityState,
    lockedAccountIds: Set<String>,
    backupStatusMessage: String,
    isBackupOperationInProgress: Boolean,
    lastDriveBackupTime: String?,
    lastDriveRestoreTime: String?,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onAccountSelectionChanged: (String, Boolean) -> Unit,
    onLockEnabledChanged: (Boolean) -> Unit,
    onBiometricEnabledChanged: (Boolean) -> Unit,
    onEditProfile: () -> Unit,
    onOpenSecuritySetup: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onBackupToDrive: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onDriveBackup: () -> Unit,
    onDriveRestore: () -> Unit,
    isDriveOperationInProgress: Boolean,
    driveBackupStatusMessage: String,
    onLogout: () -> Unit,
    onLock: () -> Unit = {},
    modifier: Modifier = Modifier,
    showTitle: Boolean = true
) {
    val busy = isBackupOperationInProgress || isDriveOperationInProgress
    val confirmation = rememberOperationConfirmation()
    Box(
        modifier = modifier.fillMaxSize().radafiqScrollBackground(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (showTitle) {
                item {
                    PageHeader(title = "Settings")
                }
            }

            item { SettingsProfile(profile, enabled = !busy, onClick = onEditProfile) }

            item {
                SettingsAction(
                    title = "Activity log",
                    icon = Icons.Outlined.History,
                    subtitle = "View customer and transaction changes.",
                    enabled = !busy,
                    onClick = onOpenActivityLog
                )
            }

            item {
                SettingsSection("Security") {
                    SecurityToggleRow(
                        title = "App lock",
                        icon = Icons.Outlined.Lock,
                        subtitle = if (securityState.hasPasscode) "Lock after time away from the app."
                            else "Set a passcode to turn on app lock.",
                        checked = securityState.lockEnabled,
                        enabled = securityState.hasPasscode && !busy,
                        onCheckedChange = onLockEnabledChanged
                    )
                    SettingsDivider()
                    SecurityToggleRow(
                        title = "Biometric unlock",
                        icon = Icons.Outlined.Fingerprint,
                        subtitle = "Changing this setting requires biometric verification.",
                        checked = securityState.biometricEnabled,
                        enabled = securityState.hasPasscode && !busy,
                        onCheckedChange = onBiometricEnabledChanged
                    )
                    SettingsDivider()
                    SettingsAction(
                        title = if (securityState.hasPasscode) "Change passcode" else "Set passcode",
                        subtitle = if (securityState.hasRecoveryQuestion) {
                            "Recovery question · ${securityState.recoveryQuestion}"
                        } else {
                            "Set a recovery question to reset your passcode."
                        },
                        icon = Icons.Outlined.Password,
                        enabled = !busy,
                        onClick = onOpenSecuritySetup
                    )
                }
            }

            item {
                SettingsSection("Google Drive") {
                    SettingsAction(
                        title = "Back up to Drive",
                        subtitle = lastDriveBackupTime?.let { "Last backup · $it" }
                            ?: "Save a copy of your ledger to your Google account.",
                        icon = Icons.Outlined.CloudUpload,
                        enabled = !busy,
                        onClick = onDriveBackup
                    )
                    SettingsDivider()
                    SettingsAction(
                        title = "Restore from Drive",
                        subtitle = lastDriveRestoreTime?.let { "Last restore · $it" }.orEmpty(),
                        icon = Icons.Outlined.CloudDownload,
                        enabled = !busy,
                        onClick = {
                            confirmation.request(
                                "Restore from Google Drive?",
                                "The backup can replace matching ledger records, your profile, and app settings.",
                                "Restore",
                                destructive = true
                            ) { onDriveRestore() }
                        }
                    )
                    SettingsStatus(driveBackupStatusMessage, isDriveOperationInProgress)
                }
            }

            item {
                SettingsSection("Backup files") {
                    SettingsAction(
                        title = "Export backup",
                        subtitle = "Save your profile, settings, and ledger as JSON.",
                        icon = Icons.Outlined.Download,
                        enabled = !busy,
                        onClick = onBackupToDrive
                    )
                    SettingsDivider()
                    SettingsAction(
                        title = "Import backup",
                        icon = Icons.Outlined.Upload,
                        enabled = !busy,
                        onClick = onRestoreFromDrive
                    )
                    SettingsStatus(backupStatusMessage, isBackupOperationInProgress)
                }
            }

            item {
                SettingsSection("Appearance") {
                    ThemeToggle(
                        dark = settingsState.themeMode == AppThemeMode.DARK,
                        onCheckedChange = { dark ->
                            onThemeModeSelected(if (dark) AppThemeMode.DARK else AppThemeMode.LIGHT)
                        }
                    )
                }
            }

            item {
                SettingsSection("Session") {
                    SettingsAction(
                        title = "Lock app",
                        icon = Icons.Outlined.Lock,
                        enabled = securityState.hasPasscode && !busy,
                        onClick = onLock
                    )
                    SettingsDivider()
                    SettingsAction(
                        title = "Sign out",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        enabled = !busy,
                        color = MaterialTheme.colorScheme.error,
                        onClick = onLogout
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsProfile(profile: UserProfile?, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (LocalRadafiqDarkTheme.current) Color.White else Color.Black
    val name = profile?.displayName.orEmpty().trim()
    val detail = profile?.businessName.orEmpty().ifBlank { profile?.email.orEmpty() }
    val photo = profile?.photoUrl.orEmpty()
    val initials = name.split(Regex("\\s+")).filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.background,
        contentColor = foreground,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(52.dp).background(
                    foreground.copy(alpha = 0.16f), MaterialTheme.shapes.medium
                ),
                contentAlignment = Alignment.Center
            ) {
                if (initials.isBlank()) {
                    RadafiqLogo(size = 52.dp)
                } else {
                    Text(initials, style = MaterialTheme.typography.titleLarge)
                }
                if (photo.isNotBlank()) {
                    AsyncImage(
                        model = photo,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().clip(MaterialTheme.shapes.medium)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name.ifBlank { "Profile" }, style = MaterialTheme.typography.headlineSmall)
                if (detail.isNotBlank()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall)
                }
                Text("Edit profile", style = MaterialTheme.typography.labelMedium)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ThemeToggle(dark: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val modeLabel = if (dark) "Dark mode" else "Light mode"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(dark, role = Role.Switch, onValueChange = onCheckedChange)
            .semantics {
                contentDescription = "Appearance"
                stateDescription = modeLabel
            }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = modeLabel,
            modifier = Modifier.clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface
        )
        Switch(
            checked = dark,
            onCheckedChange = null,
            thumbContent = {
                Crossfade(targetState = dark, animationSpec = tween(180), label = "Theme icon") { showMoon ->
                    Icon(
                        imageVector = if (showMoon) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize)
                    )
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary,
                checkedTrackColor = colors.primary,
                checkedIconColor = colors.primary,
                uncheckedThumbColor = colors.primary,
                uncheckedTrackColor = colors.surfaceContainerHighest,
                uncheckedIconColor = colors.onPrimary
            )
        )
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LedgerSectionHeading(title)
        Column(modifier = Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun SettingsAction(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    subtitle: String = "",
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.onSurface
) {
    val scheme = MaterialTheme.colorScheme
    val actionColor = if (enabled) color else scheme.onSurface.copy(alpha = 0.38f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LedgerIconTile(icon)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = actionColor)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = actionColor
        )
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun SettingsStatus(message: String, busy: Boolean) {
    if (message.isBlank() && !busy) return

    val scheme = MaterialTheme.colorScheme
    val failed = listOf("failed", "unable", "expired", "timed out", "declined").any {
        message.contains(it, ignoreCase = true)
    }
    SettingsDivider()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (failed) scheme.errorContainer else scheme.surfaceVariant)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (message.isNotBlank()) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) scheme.onErrorContainer else scheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settingsState: AppSettingsState,
    profile: UserProfile?,
    securityState: AppSecurityState,
    lockedAccountIds: Set<String>,
    backupStatusMessage: String,
    isBackupOperationInProgress: Boolean,
    lastDriveBackupTime: String?,
    lastDriveRestoreTime: String?,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onAccountSelectionChanged: (String, Boolean) -> Unit,
    onLockEnabledChanged: (Boolean) -> Unit,
    onBiometricEnabledChanged: (Boolean) -> Unit,
    onEditProfile: () -> Unit,
    onOpenSecuritySetup: () -> Unit,
    onOpenActivityLog: () -> Unit,
    onBackupToDrive: () -> Unit,
    onRestoreFromDrive: () -> Unit,
    onDriveBackup: () -> Unit,
    onDriveRestore: () -> Unit,
    isDriveOperationInProgress: Boolean,
    driveBackupStatusMessage: String,
    onLogout: () -> Unit,
    onLock: () -> Unit = {},
    onNavigateBack: () -> Unit = {}
) {
    RadafiqBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                LedgerBackBar(title = "Settings", onBack = onNavigateBack)
            }
        ) { paddingValues ->
            SettingsContent(
                settingsState = settingsState,
                profile = profile,
                securityState = securityState,
                lockedAccountIds = lockedAccountIds,
                backupStatusMessage = backupStatusMessage,
                isBackupOperationInProgress = isBackupOperationInProgress,
                lastDriveBackupTime = lastDriveBackupTime,
                lastDriveRestoreTime = lastDriveRestoreTime,
                onThemeModeSelected = onThemeModeSelected,
                onAccountSelectionChanged = onAccountSelectionChanged,
                onLockEnabledChanged = onLockEnabledChanged,
                onBiometricEnabledChanged = onBiometricEnabledChanged,
                onEditProfile = onEditProfile,
                onOpenSecuritySetup = onOpenSecuritySetup,
                onOpenActivityLog = onOpenActivityLog,
                onBackupToDrive = onBackupToDrive,
                onRestoreFromDrive = onRestoreFromDrive,
                onDriveBackup = onDriveBackup,
                onDriveRestore = onDriveRestore,
                isDriveOperationInProgress = isDriveOperationInProgress,
                driveBackupStatusMessage = driveBackupStatusMessage,
                onLogout = onLogout,
                onLock = onLock,
                modifier = Modifier.padding(paddingValues),
                showTitle = false
            )
        }
    }
}


@Composable
private fun SecurityToggleRow(
    title: String,
    icon: ImageVector,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LedgerIconTile(icon)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = radafiqSwitchColors()
        )
    }
}
