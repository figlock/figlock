package com.figlock.android.vault

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.RecoveryDraft
import uniffi.figlock_ffi.VaultSession

/** What went wrong in a form that asks for the password, for the screen to say in words. */
enum class FormProblem {
    WrongCredentials,
    SecretKeyNeeded,
    WeakPassword,
    PasswordsDiffer,
    KeyNotSaved,
    NotStored,
    BadRecoveryKey,
    NoRecoveryKey,
    NotThisVault,
    Failed,
}

internal fun CredentialException.toProblem(): FormProblem =
    when (failure) {
        CredentialFailure.WrongCredentials -> FormProblem.WrongCredentials
        CredentialFailure.SecretKeyNeeded -> FormProblem.SecretKeyNeeded
        CredentialFailure.WeakPassword -> FormProblem.WeakPassword
        CredentialFailure.NotStored -> FormProblem.NotStored
        CredentialFailure.Failed -> FormProblem.Failed
    }

internal fun RecoveryException.toProblem(): FormProblem =
    when (failure) {
        RecoveryFailure.BadKey -> FormProblem.BadRecoveryKey
        RecoveryFailure.NoRecoveryKey -> FormProblem.NoRecoveryKey
        RecoveryFailure.NotThisVault -> FormProblem.NotThisVault
        RecoveryFailure.Failed -> FormProblem.Failed
    }

/**
 * Settings > Security > Change password (ADR-0022): the current password, the new one twice, and the Secret Key when this
 * phone does not keep it. The core checks the current pair; a wrong pair changes nothing. The same flow as the iPhone
 * `ChangePasswordView`.
 */
class PasswordChangeModel(
    private val vault: VaultRepository,
    private val session: VaultSession,
    /** True when this phone keeps the Secret Key, so the form does not ask for it. */
    keepsSecretKey: Boolean,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    val current = TextFieldState()
    val newPassword = TextFieldState()
    val confirmation = TextFieldState()
    var typedSecretKey by mutableStateOf("")
    val needsSecretKey: Boolean = !keepsSecretKey

    var working by mutableStateOf(false)
        private set
    var problem by mutableStateOf<FormProblem?>(null)
        private set
    var changed by mutableStateOf(false)
        private set

    val newLongEnough: Boolean get() = PasswordRule.isLongEnough(newPassword.text.toString())
    val passwordsMatch: Boolean get() = newPassword.text.toString() == confirmation.text.toString()

    /** The new password is the one already in use: nothing would change, so the form refuses it. */
    val sameAsCurrent: Boolean
        get() = newPassword.text.isNotEmpty() && newPassword.text.toString() == current.text.toString()

    val canSubmit: Boolean
        get() =
            !working && !changed && current.text.isNotEmpty() && newLongEnough && passwordsMatch && !sameAsCurrent &&
                (!needsSecretKey || typedSecretKey.isNotBlank())

    fun clearProblem() {
        problem = null
    }

    /** Returns true when the password was changed. */
    suspend fun submit(): Boolean {
        if (!canSubmit) return false
        working = true
        problem = null
        val now = current.text.toString()
        val next = newPassword.text.toString()
        val typed = typedSecretKey.takeIf { needsSecretKey }
        val outcome =
            withContext(worker) {
                runCatching { vault.changePassword(session, now, typed, next) }.exceptionOrNull()
            }
        working = false
        if (outcome == null) {
            changed = true
            wipe()
            return true
        }
        problem = (outcome as? CredentialException)?.toProblem() ?: FormProblem.Failed
        return false
    }

    fun wipe() {
        current.clearText()
        newPassword.clearText()
        confirmation.clearText()
        typedSecretKey = ""
    }
}

/** The steps of turning the Recovery Key on, replacing it or turning it off. */
enum class RecoveryStep { Overview, Show, Verify, Confirm, TurnOff }

/** What the last change of the Recovery Key did, for the Overview to word. */
enum class RecoveryOutcome { TurnedOn, Replaced, TurnedOff }

/**
 * Settings > Security > Recovery Key (ADR-0029): shown once as a code, saved, checked by typing its last two groups, and
 * only then written into `vault.json` after the password and Secret Key were checked. Turning it off proves the
 * credentials too. Nothing is stored of the code. The same flow as the iPhone `RecoveryKeyModel`.
 */
class RecoveryKeySettingsModel(
    private val vault: VaultRepository,
    private val session: VaultSession,
    keepsSecretKey: Boolean,
    private val storage: () -> String,
    private val today: () -> String,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val onChanged: () -> Unit = {},
    /** Onboarding only: the password just chosen, so a passed check turns the key on without asking for it again. */
    private val knownPassword: String? = null,
) {
    var step by mutableStateOf(RecoveryStep.Overview)
        private set

    /** True when the vault has a Recovery Key. */
    var on by mutableStateOf(runCatching { session.hasRecoveryKey() }.getOrDefault(false))
        private set
    var outcome by mutableStateOf<RecoveryOutcome?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var problem by mutableStateOf<FormProblem?>(null)
        private set

    private var draft: RecoveryDraft? = null

    /** What the person typed from the shown code, to prove it was saved. */
    var typedTail by mutableStateOf("")
    val password = TextFieldState()
    var typedSecretKey by mutableStateOf("")
    val needsSecretKey: Boolean = !keepsSecretKey

    /** The code, for the screen to show while [step] is Show. Null in every other step. */
    fun code(): String? = if (step == RecoveryStep.Show) draft?.code() else null

    /** Make a new Recovery Key and show it. */
    fun begin() {
        if (working) return
        wipeInputs()
        draft = vault.newRecoveryDraft()
        outcome = null
        problem = null
        step = RecoveryStep.Show
    }

    /** "I have saved it": on to the check. */
    fun saved() {
        typedTail = ""
        problem = null
        step = RecoveryStep.Verify
    }

    /** The forced check that the code was saved. */
    fun verify() {
        val made = draft ?: return
        if (made.verifyTail(typedTail)) {
            problem = null
            step = RecoveryStep.Confirm
        } else {
            problem = FormProblem.KeyNotSaved
        }
    }

    /** The printable page of the shown code. The bytes hold the key: write them only where the person chose. */
    suspend fun kit(): ByteArray? {
        val made = draft ?: return null
        return withContext(worker) { runCatching { vault.recoveryKit(made, storage(), today()) }.getOrNull() }
    }

    /** Onboarding: the check, then turning the key on with the password already known. */
    suspend fun verifyThenTurnOn() {
        verify()
        val known = knownPassword ?: return
        if (step != RecoveryStep.Confirm) return
        password.setTextAndPlaceCursorAtEnd(known)
        apply()
    }

    fun askTurnOff() {
        wipeInputs()
        problem = null
        outcome = null
        step = RecoveryStep.TurnOff
    }

    val canConfirm: Boolean
        get() = !working && password.text.isNotEmpty() && (!needsSecretKey || typedSecretKey.isNotBlank())

    /** Write the shown code into the vault. */
    suspend fun apply() {
        val made = draft ?: return
        if (!canConfirm) return
        val replacing = on
        run(RecoveryOutcome.TurnedOn.takeUnless { replacing } ?: RecoveryOutcome.Replaced) { pw, typed ->
            vault.setRecoveryKey(session, made, pw, typed)
        }
    }

    suspend fun turnOff() {
        if (!canConfirm) return
        run(RecoveryOutcome.TurnedOff) { pw, typed -> vault.clearRecoveryKey(session, pw, typed) }
    }

    private suspend fun run(
        done: RecoveryOutcome,
        change: (String, String?) -> Unit,
    ) {
        working = true
        problem = null
        val pw = password.text.toString()
        val typed = typedSecretKey.takeIf { needsSecretKey }
        val failure = withContext(worker) { runCatching { change(pw, typed) }.exceptionOrNull() }
        working = false
        if (failure == null) {
            on = done != RecoveryOutcome.TurnedOff
            outcome = done
            leave()
            onChanged()
        } else {
            problem = (failure as? CredentialException)?.toProblem() ?: FormProblem.Failed
        }
    }

    /** Back one step; from the Overview there is nowhere to go. Returns true when it handled the back. */
    fun back(): Boolean {
        if (working) return true
        return when (step) {
            RecoveryStep.Overview -> {
                false
            }

            RecoveryStep.Verify -> {
                problem = null
                step = RecoveryStep.Show
                true
            }

            else -> {
                leave()
                true
            }
        }
    }

    private fun leave() {
        draft = null
        wipeInputs()
        problem = null
        step = RecoveryStep.Overview
    }

    private fun wipeInputs() {
        password.clearText()
        typedSecretKey = ""
        typedTail = ""
    }

    /** Drop everything held: the code and the typed credentials. */
    fun wipe() {
        leave()
    }
}

/** The steps of opening the vault with a Recovery Key from the unlock screen. */
enum class ForgotStep { Intro, Key, Password, SecretKey, Verify }

/**
 * "Forgot password?" > Use Recovery Key (`pairing-recovery.md` 7.3, ADR-0029): the key opens the vault, the person
 * chooses a new password and gets a new Secret Key, saves and checks it, and only then is anything stored. Backing out at
 * any step leaves the vault as it was. The same flow as the iPhone `ForgotPasswordView`.
 */
class ForgotModel(
    private val vault: VaultRepository,
    private val storage: () -> String,
    private val today: () -> String,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    var step by mutableStateOf(ForgotStep.Intro)
        private set
    var working by mutableStateOf(false)
        private set
    var problem by mutableStateOf<FormProblem?>(null)
        private set

    var recoveryKey by mutableStateOf("")
    val newPassword = TextFieldState()
    val confirmation = TextFieldState()
    var secretKeyShown by mutableStateOf(false)
    var verification by mutableStateOf("")

    private var recovering: Recovering? = null

    val newLongEnough: Boolean get() = PasswordRule.isLongEnough(newPassword.text.toString())
    val passwordsMatch: Boolean get() = newPassword.text.toString() == confirmation.text.toString()
    val canChoosePassword: Boolean get() = !working && newLongEnough && passwordsMatch

    fun clearProblem() {
        problem = null
    }

    fun begin() {
        problem = null
        step = ForgotStep.Key
    }

    /** Prove that the typed Recovery Key opens this vault. Nothing is written. */
    suspend fun checkKey() {
        if (working || recoveryKey.isBlank()) return
        working = true
        problem = null
        val code = recoveryKey.trim()
        val result = withContext(worker) { runCatching { vault.startRecovery(code) } }
        working = false
        val found = result.getOrNull()
        if (found != null) {
            recovering = found
            step = ForgotStep.Password
        } else {
            problem = (result.exceptionOrNull() as? RecoveryException)?.toProblem() ?: FormProblem.Failed
        }
    }

    /** Choose the new password and make the new Secret Key, in memory. */
    suspend fun choosePassword() {
        val held = recovering ?: return
        if (!canChoosePassword) {
            if (!passwordsMatch) problem = FormProblem.PasswordsDiffer
            return
        }
        working = true
        problem = null
        val next = newPassword.text.toString()
        val failure = withContext(worker) { runCatching { vault.prepareRecovery(held, next) }.exceptionOrNull() }
        working = false
        if (failure == null) {
            newPassword.clearText()
            confirmation.clearText()
            secretKeyShown = false
            verification = ""
            step = ForgotStep.SecretKey
        } else {
            problem =
                (failure as? CredentialException)?.toProblem()
                    ?: (failure as? RecoveryException)?.toProblem()
                    ?: FormProblem.Failed
        }
    }

    fun secretKeyText(): String = recovering?.secretKeyText().orEmpty()

    fun toVerify() {
        secretKeyShown = false
        verification = ""
        problem = null
        step = ForgotStep.Verify
    }

    /** The new Secret Key as a PDF to save or print. The bytes hold the key: write them only where the person chose. */
    suspend fun kit(): ByteArray? {
        val held = recovering ?: return null
        return withContext(worker) { held.kit(storage(), today()) }
    }

    /** The forced check that the new Secret Key was saved; only then is the new vault.json stored. */
    suspend fun finish(): VaultSession? {
        val held = recovering ?: return null
        if (working) return null
        if (!held.verify(verification.trim())) {
            problem = FormProblem.KeyNotSaved
            return null
        }
        working = true
        problem = null
        val result = withContext(worker) { runCatching { vault.commitRecovery(held) } }
        working = false
        val opened = result.getOrNull()
        if (opened == null) {
            problem = (result.exceptionOrNull() as? RecoveryException)?.toProblem() ?: FormProblem.Failed
            return null
        }
        recovering = null
        wipe()
        return opened
    }

    /** Back one step; true when it handled the back, false when the flow is at its first step. */
    fun back(): Boolean {
        if (working) return true
        problem = null
        return when (step) {
            ForgotStep.Intro -> {
                false
            }

            ForgotStep.Key -> {
                recoveryKey = ""
                step = ForgotStep.Intro
                true
            }

            ForgotStep.Password -> {
                // The vault is unchanged: only the proof that the key fits is dropped.
                recovering?.close()
                recovering = null
                newPassword.clearText()
                confirmation.clearText()
                step = ForgotStep.Key
                true
            }

            ForgotStep.SecretKey, ForgotStep.Verify -> {
                // The new credentials only existed in memory: going back discards them.
                recovering?.close()
                recovering = null
                wipe()
                step = ForgotStep.Key
                true
            }
        }
    }

    fun wipe() {
        recoveryKey = ""
        newPassword.clearText()
        confirmation.clearText()
        verification = ""
        secretKeyShown = false
    }
}
