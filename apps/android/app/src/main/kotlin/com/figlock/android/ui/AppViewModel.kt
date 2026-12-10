package com.figlock.android.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.figlock.android.vault.ClipboardCopier
import com.figlock.android.vault.PasswordRule
import com.figlock.android.vault.PasswordThrottle
import com.figlock.android.vault.PendingVault
import com.figlock.android.vault.SecretReveal
import com.figlock.android.vault.ThrottleStore
import com.figlock.android.vault.UnlockException
import com.figlock.android.vault.UnlockFailure
import com.figlock.android.vault.VaultBrowser
import com.figlock.android.vault.VaultRepository
import com.figlock.android.vault.VaultStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.VaultSession

/** The screens of onboarding and unlock (ADR-0055 decision 8). */
enum class Screen { Loading, Welcome, CreatePassword, SecretKey, Verify, Unlock, Home }

/** What went wrong, for the screen to say in words. */
enum class Problem {
    PasswordsDiffer,
    SecretKeyNotSaved,
    CouldNotCreate,
    WrongCredentials,
    SecretKeyNeeded,
    Unreadable,
    Paused,
}

/**
 * Everything the onboarding and unlock screens show and do. Argon2id is memory hard, so creating and unlocking run
 * off the main thread. Secrets (the password, the typed Secret Key, the pending vault) are cleared the moment they
 * are no longer needed, and the open session is closed on lock and when this model goes away.
 */
class AppViewModel(
    private val vault: VaultRepository,
    private val throttleStore: ThrottleStore,
    val copier: ClipboardCopier,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    var screen by mutableStateOf(Screen.Loading)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<Problem?>(null)
        private set
    var throttle by mutableStateOf(PasswordThrottle())
        private set

    /** The password fields hold their text in a [TextFieldState], which Compose's secure fields require. */
    val passwordInput = TextFieldState()
    val confirmationInput = TextFieldState()
    var verification by mutableStateOf("")
    var typedSecretKey by mutableStateOf("")
    var secretKeyShown by mutableStateOf(false)

    /** True when this phone no longer keeps the Secret Key, so the unlock screen asks for it. */
    var needsSecretKey by mutableStateOf(false)
        private set

    /** The list and search of the open vault; null while locked. */
    var browser by mutableStateOf<VaultBrowser?>(null)
        private set

    /** The item whose detail is open, and the reveal state of its secrets. */
    var selectedId by mutableStateOf<String?>(null)
        private set
    var reveal by mutableStateOf<SecretReveal?>(null)
        private set

    private var pending: PendingVault? = null
    private var session: VaultSession? = null
    private var reloadJob: Job? = null

    /** The vault is open. The vault screens (FIG-183) read it from here. */
    val openSession: VaultSession? get() = session

    init {
        viewModelScope.launch {
            val ready = withContext(worker) { vault.status() is VaultStatus.Ready }
            if (ready) {
                throttle = withContext(worker) { throttleStore.load() }
                needsSecretKey = !withContext(worker) { vault.keepsSecretKey() }
                screen = Screen.Unlock
            } else {
                screen = Screen.Welcome
            }
        }
    }

    private val password: String get() = passwordInput.text.toString()
    val passwordLongEnough: Boolean get() = PasswordRule.isLongEnough(password)
    val passwordsMatch: Boolean get() = password == confirmationInput.text.toString()
    val canContinuePassword: Boolean get() = passwordLongEnough && passwordsMatch && !busy

    fun secretKeyText(): String = pending?.secretKeyText().orEmpty()

    fun beginCreation() {
        clearProblem()
        screen = Screen.CreatePassword
    }

    fun back() {
        clearProblem()
        when (screen) {
            Screen.CreatePassword -> {
                screen = Screen.Welcome
            }

            Screen.SecretKey -> {
                // The vault only exists in memory until the check passes: going back discards it.
                pending = null
                secretKeyShown = false
                screen = Screen.CreatePassword
            }

            Screen.Verify -> {
                screen = Screen.SecretKey
            }

            else -> {
                return
            }
        }
    }

    /** Make the vault in memory and show its Secret Key. Nothing is stored yet. */
    fun startCreation() {
        if (!canContinuePassword) {
            problem = if (passwordsMatch) null else Problem.PasswordsDiffer
            return
        }
        busy = true
        clearProblem()
        viewModelScope.launch {
            val made = withContext(worker) { runCatching { vault.startCreation(password) } }
            busy = false
            val vaultInMemory = made.getOrNull()
            if (vaultInMemory == null) {
                problem = Problem.CouldNotCreate
            } else {
                pending = vaultInMemory
                secretKeyShown = false
                screen = Screen.SecretKey
            }
        }
    }

    fun continueToVerify() {
        secretKeyShown = false
        verification = ""
        screen = Screen.Verify
    }

    /** The forced check that the Secret Key was saved; only then is the vault stored and opened. */
    fun finishCreation() {
        val made = pending ?: return
        if (busy) return
        if (!made.verify(verification.trim())) {
            problem = Problem.SecretKeyNotSaved
            return
        }
        busy = true
        clearProblem()
        viewModelScope.launch {
            val stored = withContext(worker) { runCatching { vault.commit(made) } }
            busy = false
            val opened = stored.getOrNull()
            if (opened == null) {
                problem = Problem.CouldNotCreate
            } else {
                pending = null
                clearSecrets()
                openVault(opened)
            }
        }
    }

    fun unlock() {
        if (busy) return
        val now = clock()
        if (throttle.isPaused(now)) {
            problem = Problem.Paused
            return
        }
        if (passwordInput.text.isEmpty()) return
        if (needsSecretKey && typedSecretKey.isBlank()) {
            problem = Problem.SecretKeyNeeded
            return
        }
        busy = true
        clearProblem()
        viewModelScope.launch {
            val typed = typedSecretKey.trim().takeIf { it.isNotEmpty() }
            val result = withContext(worker) { runCatching { vault.unlock(password, typed) } }
            busy = false
            val opened = result.getOrNull()
            if (opened == null) {
                unlockFailed(result.exceptionOrNull())
            } else {
                throttle = throttle.recordSuccess()
                withContext(worker) { throttleStore.save(throttle) }
                clearSecrets()
                openVault(opened)
            }
        }
    }

    private suspend fun unlockFailed(failure: Throwable?) {
        when ((failure as? UnlockException)?.failure) {
            UnlockFailure.WrongCredentials -> {
                throttle = throttle.recordFailure(clock())
                withContext(worker) { throttleStore.save(throttle) }
                problem = Problem.WrongCredentials
            }

            UnlockFailure.NotSetUp -> {
                needsSecretKey = true
                problem = Problem.SecretKeyNeeded
            }

            else -> {
                problem = Problem.Unreadable
            }
        }
    }

    private fun openVault(opened: VaultSession) {
        session = opened
        val opening = VaultBrowser(opened, vault.log())
        browser = opening
        screen = Screen.Home
        reloadJob = viewModelScope.launch { opening.reload() }
    }

    fun openItem(id: String) {
        val open = session ?: return
        reveal?.hideAll()
        reveal = SecretReveal({ field -> open.revealField(id, field) })
        selectedId = id
    }

    fun closeItem() {
        reveal?.hideAll()
        reveal = null
        selectedId = null
    }

    fun search(text: String) {
        viewModelScope.launch { browser?.search(text) }
    }

    /** Close the vault and ask for the password again. */
    fun lock() {
        closeItem()
        copier.clearNow()
        browser = null
        closeSession()
        clearSecrets()
        needsSecretKey = false
        screen = Screen.Unlock
        viewModelScope.launch { needsSecretKey = !withContext(worker) { vault.keepsSecretKey() } }
    }

    fun clearProblem() {
        problem = null
    }

    private fun clearSecrets() {
        passwordInput.clearText()
        confirmationInput.clearText()
        verification = ""
        typedSecretKey = ""
        secretKeyShown = false
    }

    private fun closeSession() {
        reloadJob?.cancel()
        reloadJob = null
        session?.close()
        session = null
    }

    override fun onCleared() {
        copier.clearNow()
        closeSession()
        pending = null
    }
}
