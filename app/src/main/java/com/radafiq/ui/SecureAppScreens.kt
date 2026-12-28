package com.radafiq.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.radafiq.data.profile.UserProfile

private val RecoveryQuestions = listOf(
    "What private phrase did you choose?",
    "What was your first pet's name?",
    "What city were you born in?",
    "What was the name of your first school?"
)

@Composable
fun ProfileSetupScreen(
    profile: UserProfile?,
    onSave: (displayName: String, businessName: String, email: String, photoUrl: String) -> Unit,
    onSignInWithGoogle: (() -> Unit)? = null,
    googleAccountEmail: String? = null,
    canSaveProfile: Boolean = true,
    googleSignInInProgress: Boolean = false,
    statusErrorMessage: String = "",
    profileSaveInProgress: Boolean = false
) {
    val confirmation = rememberOperationConfirmation()
    var displayName by remember(profile?.displayName) { mutableStateOf(profile?.displayName.orEmpty()) }
    var businessName by remember(profile?.businessName) { mutableStateOf(profile?.businessName.orEmpty()) }
    var email by remember(profile?.email) { mutableStateOf(profile?.email.orEmpty()) }
    var photoUrl by remember(profile?.photoUrl) { mutableStateOf(profile?.photoUrl.orEmpty()) }

    RadafiqBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadafiqLogo()
                Text("Radafiq", style = MaterialTheme.typography.titleMedium)
            }
            PageHeader(
                title = if (profile?.isProfileComplete == true) "Edit profile" else "Set up your profile",
                subtitle = if (profile?.isProfileComplete == true) {
                    "Update the name and business details shown on your ledger."
                } else {
                    "Enter the name and business details you use on your ledger."
                }
            )

            // Google Sign-In card
            if (onSignInWithGoogle != null) {
                val isSignedIn = !googleAccountEmail.isNullOrBlank()
                FlowCard(
                    accentColor = if (isSignedIn) MaterialTheme.colorScheme.secondary
                                  else MaterialTheme.colorScheme.primary
                ) {
                    if (isSignedIn) {
                        // Already signed in — show account info
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✓",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Signed in with Google",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = googleAccountEmail.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "Sign in with Google",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Connect your Google account to sync your ledger. Drive restore is available in Settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                confirmation.request(
                                    "Sign in with Google?",
                                    "Switch to the ledger linked to your Google account.",
                                    "Sign in"
                                ) { onSignInWithGoogle() }
                            },
                            enabled = !googleSignInInProgress && !profileSaveInProgress,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (googleSignInInProgress) "Signing in…" else "Continue with Google")
                        }
                    }
                }
            }

            if (statusErrorMessage.isNotBlank()) {
                Text(
                    text = statusErrorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            FlowCard(accentColor = MaterialTheme.colorScheme.secondary) {
                // Profile photo
                if (photoUrl.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .align(Alignment.CenterHorizontally)
                    ) {
                        coil.compose.AsyncImage(
                            model = photoUrl,
                            contentDescription = "Profile photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                Text(
                    text = "Profile details",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Your Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = businessName,
                    onValueChange = { businessName = it },
                    label = { Text("Business / Shop Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    // FIX-4: Show error when email format is invalid
                    isError = email.isNotBlank() &&
                        !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches(),
                    supportingText = if (email.isNotBlank() &&
                        !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()
                    ) {
                        { Text("Enter a valid email address") }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (!canSaveProfile) {
                    Text("Sign in with Google to save your profile.", style = MaterialTheme.typography.bodySmall)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Button(
                    onClick = {
                        confirmation.request(
                            "Save profile?",
                            "This saves the name and contact details used on your Radafiq profile.",
                            "Save profile"
                        ) { onSave(displayName, businessName, email, photoUrl) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canSaveProfile && !profileSaveInProgress && !googleSignInInProgress &&
                        displayName.isNotBlank() && businessName.isNotBlank() &&
                        (email.isBlank() || android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches())
                ) {
                    Text(if (profileSaveInProgress) "Saving…" else "Save Profile")
                }
            }
        }
    }
}

@Composable
fun SecuritySetupScreen(
    onLogout: () -> Unit,
    onUsePreviousPin: (() -> Unit)? = null,
    onSave: suspend (
        passcode: String,
        recoveryQuestion: String,
        recoveryAnswer: String
    ) -> Unit
) {
    val confirmation = rememberOperationConfirmation()
    val submission = rememberSecuritySubmission()
    var passcode by remember { mutableStateOf("") }
    var confirmPasscode by remember { mutableStateOf("") }
    var selectedRecoveryQuestion by remember { mutableStateOf(RecoveryQuestions.first()) }
    var recoveryAnswer by remember { mutableStateOf("") }

    val passcodesMatch = passcode.length == 6 && passcode == confirmPasscode
    val hasRecoveryDetails = selectedRecoveryQuestion.isNotBlank() && recoveryAnswer.trim().length >= 6

    RadafiqBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(32.dp))

            PageHeader(
                title = "Secure your ledger",
                subtitle = "Set a passcode and recovery question to protect access to Radafiq."
            )

            FlowCard(accentColor = MaterialTheme.colorScheme.primary) {
                OutlinedTextField(
                    value = passcode,
                    onValueChange = { passcode = it.filter(Char::isDigit).take(6) },
                    label = { Text("Create Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = confirmPasscode,
                    onValueChange = { confirmPasscode = it.filter(Char::isDigit).take(6) },
                    label = { Text("Confirm Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                RecoveryQuestionDropdown(
                    questions = RecoveryQuestions,
                    selectedQuestion = selectedRecoveryQuestion,
                    onQuestionSelected = { selectedRecoveryQuestion = it },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = recoveryAnswer,
                    onValueChange = { recoveryAnswer = it },
                    label = { Text("Recovery Answer") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Choose a private answer of at least 6 characters. Capitalization is ignored.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                submission.Error()

                if (passcode.isNotBlank() && !passcodesMatch) {
                    Text(
                        text = "Passcodes must match and contain exactly 6 digits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        confirmation.request(
                            "Set app passcode?",
                            "This sets the passcode and recovery answer used to protect your ledger.",
                            "Set passcode"
                        ) {
                            submission.run { onSave(passcode, selectedRecoveryQuestion, recoveryAnswer) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !submission.busy && passcodesMatch && hasRecoveryDetails
                ) {
                    Text(if (submission.busy) "Saving…" else "Save security setup")
                }
                if (onUsePreviousPin != null) {
                    TextButton(onClick = onUsePreviousPin, enabled = !submission.busy) {
                        Text("Use my previous PIN")
                    }
                }
                TextButton(onClick = onLogout, enabled = !submission.busy) { Text("Sign out") }
            }
        }
    }
}

@Composable
fun ChangePasscodeScreen(
    currentRecoveryQuestion: String,
    onShowRecoveryKey: () -> Unit,
    onSave: suspend (
        currentPasscode: String,
        newPasscode: String,
        recoveryQuestion: String,
        recoveryAnswer: String
    ) -> Unit
) {
    val confirmation = rememberOperationConfirmation()
    var currentPasscode by remember { mutableStateOf("") }
    var newPasscode by remember { mutableStateOf("") }
    var confirmPasscode by remember { mutableStateOf("") }
    val availableQuestions = remember(currentRecoveryQuestion) {
        (listOf(currentRecoveryQuestion).filter { it in RecoveryQuestions } + RecoveryQuestions).distinct()
    }
    var selectedRecoveryQuestion by remember(currentRecoveryQuestion) {
        mutableStateOf(availableQuestions.firstOrNull().orEmpty())
    }
    var recoveryAnswer by remember { mutableStateOf("") }
    val submission = rememberSecuritySubmission()

    val passcodesMatch = newPasscode.length == 6 && newPasscode == confirmPasscode
    val canSave = currentPasscode.isNotBlank() &&
        passcodesMatch &&
        selectedRecoveryQuestion.isNotBlank() &&
        (recoveryAnswer.trim().length >= 6 || (recoveryAnswer.isBlank() && selectedRecoveryQuestion == currentRecoveryQuestion))

    RadafiqBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(32.dp))

            PageHeader(
                title = "Change passcode",
                subtitle = "Enter your current passcode to set a new one."
            )

            FlowCard(accentColor = MaterialTheme.colorScheme.primary) {
                OutlinedTextField(
                    value = currentPasscode,
                    onValueChange = {
                        currentPasscode = it.filter(Char::isDigit).take(6)
                        submission.message = ""
                    },
                    label = { Text("Existing Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = newPasscode,
                    onValueChange = {
                        newPasscode = it.filter(Char::isDigit).take(6)
                        submission.message = ""
                    },
                    label = { Text("New Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = confirmPasscode,
                    onValueChange = {
                        confirmPasscode = it.filter(Char::isDigit).take(6)
                        submission.message = ""
                    },
                    label = { Text("Confirm New Passcode") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))

                RecoveryQuestionDropdown(
                    questions = availableQuestions,
                    selectedQuestion = selectedRecoveryQuestion,
                    onQuestionSelected = {
                        selectedRecoveryQuestion = it
                        submission.message = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = recoveryAnswer,
                    onValueChange = {
                        recoveryAnswer = it
                        submission.message = ""
                    },
                    label = { Text("Recovery Answer") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Leave the answer blank to keep it. Recovery ignores capitalization and requires Google confirmation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )

                if (newPasscode.isNotBlank() && !passcodesMatch) {
                    Text(
                        text = "New passcodes must match and contain exactly 6 digits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }

                submission.Error()

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        confirmation.request(
                            "Change app passcode?",
                            "The new passcode and recovery answer will replace your current ones.",
                            "Change passcode"
                        ) {
                            submission.run { onSave(currentPasscode, newPasscode, selectedRecoveryQuestion, recoveryAnswer) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !submission.busy && canSave
                ) {
                    Text(if (submission.busy) "Saving…" else "Update PIN")
                }
                TextButton(onClick = onShowRecoveryKey, enabled = !submission.busy) {
                    Text("View backup recovery key")
                }
            }
        }
    }
}

@Composable
fun AppLockScreen(
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    recoveryQuestion: String,
    errorMessage: String,
    onUnlockWithPasscode: suspend (String) -> Unit,
    onUnlockWithBiometric: (() -> Unit)?,
    onLogout: () -> Unit,
    onCancelMigration: (() -> Unit)? = null,
    onResetWithRecovery: (suspend (recoveryAnswer: String, newPasscode: String) -> Unit)? = null
) {
    val confirmation = rememberOperationConfirmation()
    var passcode by remember { mutableStateOf("") }
    var showRecoveryFlow by remember(recoveryQuestion) { mutableStateOf(false) }
    var recoveryAnswer by remember { mutableStateOf("") }
    var newPasscode by remember { mutableStateOf("") }
    var confirmNewPasscode by remember { mutableStateOf("") }
    val submission = rememberSecuritySubmission()
    // false = biometric prompt shown first; true = PIN entry shown (after biometric dismissed/failed)
    var showPinEntry by remember { mutableStateOf(false) }
    val recoveryAvailable = recoveryQuestion.isNotBlank() && onResetWithRecovery != null
    val recoveryPasscodesMatch = newPasscode.length == 6 && newPasscode == confirmNewPasscode
    val canUseBiometric = biometricEnabled && biometricAvailable && onUnlockWithBiometric != null

    // Auto-trigger biometric on first composition
    LaunchedEffect(Unit) {
        if (canUseBiometric) {
            onUnlockWithBiometric()
        } else {
            showPinEntry = true
        }
    }

    // When parent signals biometric failed, switch to PIN
    LaunchedEffect(errorMessage) {
        if (errorMessage.isNotBlank() && !showPinEntry) {
            showPinEntry = true
        }
    }

    RadafiqBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RadafiqLogo(size = 58.dp)

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (onCancelMigration != null) "Transfer your previous PIN" else "Unlock Radafiq",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = if (showRecoveryFlow) {
                    "Answer your saved recovery question to reset the passcode."
                } else if (!showPinEntry && canUseBiometric) {
                    "Verify with biometrics to continue."
                } else if (onCancelMigration != null) {
                    "Confirm your previous PIN to link this device’s app lock to the signed-in Google account."
                } else if (submission.busy) {
                    "Checking PIN…"
                } else {
                    "Enter passcode to continue."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
            )

            if (showRecoveryFlow) {
                FlowCard(
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = recoveryQuestion,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = recoveryAnswer,
                        onValueChange = {
                            recoveryAnswer = it
                            submission.message = ""
                        },
                        label = { Text("Recovery Answer") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = newPasscode,
                        onValueChange = {
                            newPasscode = it.filter(Char::isDigit).take(6)
                            submission.message = ""
                        },
                        label = { Text("New Passcode") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = confirmNewPasscode,
                        onValueChange = {
                            confirmNewPasscode = it.filter(Char::isDigit).take(6)
                            submission.message = ""
                        },
                        label = { Text("Confirm New Passcode") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (newPasscode.isNotBlank() && !recoveryPasscodesMatch) {
                        Text(
                            text = "New passcodes must match and contain exactly 6 digits.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            confirmation.request(
                                "Reset app passcode?",
                                "Answer your recovery question and confirm your Google account to set a new PIN.",
                                "Reset passcode"
                            ) {
                                submission.run { onResetWithRecovery?.invoke(recoveryAnswer, newPasscode) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !submission.busy && recoveryAnswer.isNotBlank() && recoveryPasscodesMatch
                    ) {
                        Text(if (submission.busy) "Verifying…" else "Reset PIN")
                    }
                    TextButton(
                        onClick = {
                            showRecoveryFlow = false
                            submission.message = ""
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Back to Unlock")
                    }
                }
            } else {
                    if (!showPinEntry && canUseBiometric) {
                        // Biometric pending — show fingerprint icon + option to use PIN instead
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = "Biometric unlock",
                                modifier = Modifier
                                    .size(64.dp)
                                    .clickable(
                                        indication = null,
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                    ) {
                                        passcode = ""
                                        submission.message = ""
                                        onUnlockWithBiometric()
                                    },
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        TextButton(
                            onClick = {
                                showPinEntry = true
                                submission.message = ""
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Use PIN instead")
                        }
                    } else {
                        // PIN entry with number pad
                        LaunchedEffect(passcode) {
                            if (passcode.length == 6) {
                                val entered = passcode
                                submission.run {
                                    try {
                                        onUnlockWithPasscode(entered)
                                    } finally {
                                        passcode = ""
                                    }
                                }
                            }
                        }

                        // Passcode dots
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            repeat(6) { index ->
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp)
                                        .size(14.dp)
                                        .background(
                                            color = if (index < passcode.length)
                                                MaterialTheme.colorScheme.primary
                                            else
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.30f),
                                            shape = CircleShape
                                        )
                                )
                            }
                        }

                        // Number pad
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val numberRows = listOf(
                                listOf("1", "2", "3"),
                                listOf("4", "5", "6"),
                                listOf("7", "8", "9"),
                            )
                            numberRows.forEach { row ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    row.forEach { digit ->
                                        NumberPadKey(
                                            digit = digit,
                                            onClick = {
                                                if (!submission.busy && passcode.length < 6) {
                                                    passcode += digit
                                                    submission.message = ""
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            // Bottom row: biometric | 0 | backspace
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Biometric button
                                Box(
                                    modifier = Modifier.size(72.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (canUseBiometric) {
                                        IconButton(
                                            onClick = {
                                                passcode = ""
                                                submission.message = ""
                                                onUnlockWithBiometric()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Fingerprint,
                                                contentDescription = "Use biometrics",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(32.dp)
                                            )
                                        }
                                    }
                                }
                                NumberPadKey(
                                    digit = "0",
                                    onClick = {
                                        if (!submission.busy && passcode.length < 6) {
                                            passcode += "0"
                                            submission.message = ""
                                        }
                                    }
                                )
                                // Backspace
                                Box(
                                    modifier = Modifier.size(72.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (passcode.isNotEmpty()) {
                                                passcode = passcode.dropLast(1)
                                                submission.message = ""
                                            }
                                        },
                                        enabled = !submission.busy && passcode.isNotEmpty()
                                    ) {
                                        Text(
                                            text = "⌫",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        if (recoveryAvailable) {
                            Spacer(modifier = Modifier.height(12.dp))
                            TextButton(
                                onClick = {
                                    showRecoveryFlow = true
                                    submission.message = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Forgot Passcode?")
                            }
                        }
                    }
                }

                val message = submission.message.ifBlank {
                    if (showRecoveryFlow) "" else errorMessage
                }
                if (message.isNotBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                if (onCancelMigration != null) {
                    TextButton(onClick = onCancelMigration, enabled = !submission.busy) { Text("Back to security setup") }
                }
                TextButton(onClick = onLogout, enabled = !submission.busy) { Text("Sign out") }
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecoveryQuestionDropdown(
    questions: List<String>,
    selectedQuestion: String,
    onQuestionSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedQuestion,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Recovery Question") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(type = MenuAnchorType.PrimaryNotEditable, enabled = true)
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            questions.forEach { question ->
                DropdownMenuItem(
                    text = { Text(question) },
                    onClick = {
                        expanded = false
                        onQuestionSelected(question)
                    }
                )
            }
        }
    }
}

@Composable
private fun NumberPadKey(
    digit: String,
    onClick: () -> Unit
) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bgAlpha by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(100),
        label = "numpad-bg"
    )

    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isPressed) 0.60f else 0f)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = digit,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
