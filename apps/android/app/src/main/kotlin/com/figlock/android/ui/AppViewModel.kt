package com.figlock.android.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.figlock.android.auth.DriveAccess
import com.figlock.android.auth.SignInFailure
import com.figlock.android.autofill.LiveVault
import com.figlock.android.vault.AddDeviceModel
import com.figlock.android.vault.AppSettings
import com.figlock.android.vault.Appearance
import com.figlock.android.vault.AutoLock
import com.figlock.android.vault.BiometricGate
import com.figlock.android.vault.BreachRangeFetcher
import com.figlock.android.vault.ClipboardCopier
import com.figlock.android.vault.DeleteProblem
import com.figlock.android.vault.DeleteResult
import com.figlock.android.vault.DeviceNicknames
import com.figlock.android.vault.DevicesModel
import com.figlock.android.vault.EditException
import com.figlock.android.vault.EditFailure
import com.figlock.android.vault.ExportModel
import com.figlock.android.vault.ForgotModel
import com.figlock.android.vault.ImportModel
import com.figlock.android.vault.ItemDraft
import com.figlock.android.vault.ItemKind
import com.figlock.android.vault.OpenException
import com.figlock.android.vault.OpenFailure
import com.figlock.android.vault.Pairing
import com.figlock.android.vault.PasswordChangeModel
import com.figlock.android.vault.PasswordHealthModel
import com.figlock.android.vault.PasswordRule
import com.figlock.android.vault.PasswordThrottle
import com.figlock.android.vault.PendingVault
import com.figlock.android.vault.PresenceCheck
import com.figlock.android.vault.PwnedRangeService
import com.figlock.android.vault.QuickEnd
import com.figlock.android.vault.QuickOn
import com.figlock.android.vault.QuickOpen
import com.figlock.android.vault.QuickUnlock
import com.figlock.android.vault.RecoveryKeySettingsModel
import com.figlock.android.vault.SecretReveal
import com.figlock.android.vault.SyncProblem
import com.figlock.android.vault.SyncResult
import com.figlock.android.vault.ThrottleStore
import com.figlock.android.vault.UnlockException
import com.figlock.android.vault.UnlockFailure
import com.figlock.android.vault.VaultBrowser
import com.figlock.android.vault.VaultEditor
import com.figlock.android.vault.VaultItem
import com.figlock.android.vault.VaultRepository
import com.figlock.android.vault.VaultStatus
import com.figlock.android.vault.VaultSync
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.figlock_ffi.UnlockKey
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.deleteRemoteConfirmed
import uniffi.figlock_ffi.inviteCodeCanonical
import uniffi.figlock_ffi.inviteCodeIsValid
import uniffi.figlock_ffi.syncBackoffSecs
import uniffi.figlock_ffi.syncIntervalSecs

/** The one line under the vault title that says how syncing stands. */
enum class SyncLine { None, Syncing, Synced, Offline, Attention }

/** The screens of onboarding and unlock (ADR-0055 decision 8). */
enum class Screen {
    Loading,
    Welcome,
    CreatePassword,
    SecretKey,
    Verify,
    Recovery,
    Existing,
    PairCode,
    PairWait,
    Unlock,
    Forgot,
    Home,
}

/** The pages of Settings. [Main] is the Settings tab; the others open from it. No page: the Vault tab. */
enum class SettingsPage {
    Main,
    Security,
    Biometric,
    ChangePassword,
    RecoveryKey,
    Sync,
    Devices,
    Health,
    Import,
    Export,
    About,
    RemoveVault,
}

/** A question over Settings: pick the appearance or the auto-lock time, or confirm removing the vault. */
enum class SettingsDialog { Appearance, AutoLock, RemoveVault }

/** A short confirmation shown at the top of a Settings page. */
enum class SettingsNotice {
    SyncStopped,
    SyncForeign,
    DriveCopyDeleted,
    KitSaved,
    KitFailed,
    QuickOn,
    QuickOff,
    QuickNotHardware,
    QuickFailed,
}

/** What went wrong when Settings asked for the password to turn fingerprint unlock on. */
enum class QuickProblem { WrongPassword, Paused }

/** What went wrong, for the screen to say in words. */
enum class Problem {
    PasswordsDiffer,
    SecretKeyNotSaved,
    CouldNotCreate,
    WrongCredentials,
    SecretKeyNeeded,
    Unreadable,
    Paused,
    DriveNotConfigured,
    SignInCancelled,
    SignInDenied,
    SignInRejected,
    SignInNoRefresh,
    SignInBroader,
    DriveUnavailable,
    NoVaultInDrive,
    DriveSignInNeeded,
    DriveDamaged,
    CouldNotOpen,
    InvalidCode,
    NotAPairingQr,
    ScannerUnavailable,
    AlreadyAnswered,
    JoinFailed,
    JoinWrongPassword,
    CouldNotRemove,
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
    private val drive: DriveAccess,
    private val sync: VaultSync,
    private val quick: QuickUnlock? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val nicknames: DeviceNicknames = DeviceNicknames.InMemory(),
    private val breachService: BreachRangeFetcher = PwnedRangeService(),
    private val appSettings: AppSettings = AppSettings.InMemory(),
    private val live: LiveVault = LiveVault(),
) : ViewModel() {
    var screen by mutableStateOf(Screen.Loading)
        private set

    /** True while the system fingerprint prompt is up, before any unlocking work starts. */
    private var quickPrompting = false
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

    /** The item being added or edited, and why the last save did not happen. */
    var draft by mutableStateOf<ItemDraft?>(null)
        private set
    var saveFailure by mutableStateOf<EditFailure?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    /** Which of the vault's overlays is up: the kind picker, the delete question, or the recently deleted list. */
    var pickingKind by mutableStateOf(false)
        private set
    var confirmingDelete by mutableStateOf(false)
        private set
    var showingDeleted by mutableStateOf(false)
        private set

    /** The vault found in Google Drive, ready to be opened on this phone. */
    var foundInDrive by mutableStateOf(false)
        private set

    /** Joining by pairing: the code typed, the words to compare, and the request waiting for the trusted device. */
    var codeInput by mutableStateOf("")
    var fingerprint by mutableStateOf("")
        private set
    private var pairing: Pairing? = null
    private var pollJob: Job? = null

    /** How syncing with Google Drive stands, for the line under the vault title. */
    var syncLine by mutableStateOf(SyncLine.None)
        private set
    var syncProblem by mutableStateOf<SyncProblem?>(null)
        private set

    /**
     * Sync was just turned on and the first sync has not said yet whether this Drive can be used. The screens show a
     * short "checking" state instead of the synced controls, which would flash up before a different vault is found.
     */
    var syncVerifying by mutableStateOf(false)
        private set

    /** True when the vault is kept in Google Drive. */
    var syncEnabled by mutableStateOf(sync.enabled)
        private set

    /** The person chose "create a new vault and keep it in this Google Drive". */
    var keepInDrive by mutableStateOf(false)
        private set

    /** When this phone last finished a sync with Drive, milliseconds since the epoch; null when it never did. */
    var lastSyncMs by mutableStateOf<Long?>(null)
        private set

    /** Which Settings page is up, or null on the Vault tab. */
    var settingsPage by mutableStateOf<SettingsPage?>(null)
        private set
    var settingsNotice by mutableStateOf<SettingsNotice?>(null)
        private set

    /** True while this phone keeps the Secret Key, so Settings can make a PDF of it. Read when Security opens. */
    var keepsSecretKey by mutableStateOf(false)
        private set

    /** The system fingerprint prompt of the visible activity; null while there is none. */
    var gate: BiometricGate? = null

    /** Fingerprint unlock is on for this vault on this phone. */
    var quickOn by mutableStateOf(false)
        private set

    /**
     * True once the fingerprint prompt ended without opening the vault (a miss, a cancel or "Use password"), or the
     * person asked for the password form. The unlock screen then shows the password form instead of the quiet screen
     * it keeps behind the prompt (FIG-382).
     */
    var quickFellBack by mutableStateOf(false)
        private set

    /**
     * Ask whether to turn fingerprint unlock on. Only once, at the end of onboarding (FIG-398): never after a later
     * password unlock. The key waits in [pendingKey], or is made from [onboardingPassword] when the answer is yes.
     */
    var quickOffer by mutableStateOf(false)
        private set

    /** The optional Recovery Key step that follows the Secret Key check (FIG-396); null outside onboarding. */
    var onboardingRecovery by mutableStateOf<RecoveryKeySettingsModel?>(null)
        private set

    /** The password just chosen, kept in memory until the end of onboarding for the Recovery Key and fingerprint offer. */
    private var onboardingPassword: String? = null

    /** An existing vault was just downloaded: its first password unlock is the end of onboarding, so it may offer. */
    private var offerQuickAfterUnlock = false

    /** Why fingerprint unlock turned itself off, shown once on the unlock screen. */
    var quickEnded by mutableStateOf<QuickEnd?>(null)
        private set

    /** Settings asked to turn it on and wants the password; the typed text and what went wrong. */
    var quickAsking by mutableStateOf(false)
        private set
    var quickAskBusy by mutableStateOf(false)
        private set
    var quickAskProblem by mutableStateOf<QuickProblem?>(null)
        private set
    val quickPasswordInput = TextFieldState()
    private var pendingKey: UnlockKey? = null

    /** The Secret Key on the Security page: masked, shown for 10 seconds on request, then masked again. */
    val keyReveal = SecretReveal({ vault.keptSecretKey() })

    /** Settings > Devices and Settings > Password health: made when the page opens, dropped when it closes or on lock. */
    var devices by mutableStateOf<DevicesModel?>(null)
        private set
    var health by mutableStateOf<PasswordHealthModel?>(null)
        private set

    /** The system prompt that proves it is the person (fingerprint, face or screen lock); null while no activity shows. */
    var presence: PresenceCheck? = null

    /** The Add device sheet over Settings > Devices; null while it is closed. */
    var addDevice by mutableStateOf<AddDeviceModel?>(null)
        private set

    /** Settings > General: the colors and how long the app may stay out of sight before the vault locks. */
    var appearance by mutableStateOf(appSettings.appearance)
        private set
    var autoLock by mutableStateOf(appSettings.autoLock)
        private set

    /** The question over Settings that is up, if any. */
    var settingsDialog by mutableStateOf<SettingsDialog?>(null)
        private set

    /** Settings > Import and Settings > Export: made when the page opens, dropped when it closes or on lock. */
    var importer by mutableStateOf<ImportModel?>(null)
        private set
    var exporter by mutableStateOf<ExportModel?>(null)
        private set

    /** True when the vault has a Recovery Key, for the Forgot password screen. Null until read. */
    var hasRecoveryKey by mutableStateOf<Boolean?>(null)
        private set

    /** Opening the vault with a Recovery Key from the Forgot password screen; null until the person starts it. */
    var forgot by mutableStateOf<ForgotModel?>(null)
        private set

    /** Settings > Security > Change password and > Recovery Key: made when the page opens, dropped when it closes. */
    var passwordChange by mutableStateOf<PasswordChangeModel?>(null)
        private set
    var recoveryKeySettings by mutableStateOf<RecoveryKeySettingsModel?>(null)
        private set

    /** Counts the times the app came back to the screen, so a row that shows a system setting reads it again. */
    var resumes by mutableIntStateOf(0)
        private set

    /** True while a screen outside this app (a file picker, the screen lock check) is up. */
    private var systemScreenOpen = false
    private var leftAtMs: Long? = null
    private var leftForSystemScreen = false

    /** The Google account this phone is signed in with, for the Sync page. Null until known. */
    var accountEmail by mutableStateOf<String?>(null)
        private set

    /** The typed confirmation for deleting the Drive copy; null while that question is not up. */
    var deleteDriveTyped by mutableStateOf<String?>(null)
        private set
    var deleteDriveBusy by mutableStateOf(false)
        private set
    var deleteDriveProblem by mutableStateOf<DeleteProblem?>(null)
        private set
    private var syncRunning = false
    private var syncAgain = false
    private var syncJob: Job? = null
    private var autoSyncJob: Job? = null
    private var failures = 0

    private var editor: VaultEditor? = null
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
                refreshQuick()
                screen = Screen.Unlock
            } else {
                screen = Screen.Welcome
            }
        }
    }

    /** Counts the changes made to [quickOn] by an action, so a slower read of the files cannot undo them. */
    private var quickVersion = 0

    private fun changeQuickOn(on: Boolean) {
        quickVersion++
        quickOn = on
    }

    private suspend fun refreshQuick() {
        val version = quickVersion
        val ids = withContext(worker) { vault.quickUnlockIds() }
        val on = ids != null && withContext(worker) { quick?.isOn(ids.first) == true }
        // A change made while this read ran (quick unlock ended, turned off or on) is newer than what was read.
        if (version == quickVersion) quickOn = on
    }

    private val password: String get() = passwordInput.text.toString()
    val passwordLongEnough: Boolean get() = PasswordRule.isLongEnough(password)
    val passwordsMatch: Boolean get() = password == confirmationInput.text.toString()
    val canContinuePassword: Boolean get() = passwordLongEnough && passwordsMatch && !busy

    fun secretKeyText(): String = pending?.secretKeyText().orEmpty()

    /** "Open an existing vault": the person has a vault in Google Drive and wants it on this phone. */
    fun beginExisting() {
        clearProblem()
        foundInDrive = false
        screen = Screen.Existing
        if (drive.signedIn) lookInDrive()
    }

    /** True when the person is signed in to Google, so a missing vault can be made right there. */
    val signedInToDrive: Boolean get() = drive.signedIn

    /** True in a build that has a Google client id; without one the screen says so instead of opening a browser. */
    val driveConfigured: Boolean get() = drive.configured

    fun signInIntent(): android.content.Intent? {
        if (!drive.configured) {
            problem = Problem.DriveNotConfigured
            return null
        }
        clearProblem()
        return drive.authorizationIntent()
    }

    /** The result of Google's consent page. */
    fun finishSignIn(result: android.content.Intent?) {
        busy = true
        drive.complete(result) { failure ->
            if (failure == null) {
                busy = false
                lookInDrive()
            } else {
                busy = false
                problem = signInProblem(failure)
            }
        }
    }

    private fun signInProblem(failure: SignInFailure): Problem =
        when (failure) {
            SignInFailure.Cancelled -> Problem.SignInCancelled
            SignInFailure.AccessDenied -> Problem.SignInDenied
            SignInFailure.ClientRejected -> Problem.SignInRejected
            SignInFailure.NoRefreshToken -> Problem.SignInNoRefresh
            SignInFailure.BroaderScope -> Problem.SignInBroader
            SignInFailure.Unavailable -> Problem.DriveUnavailable
        }

    private fun lookInDrive() {
        busy = true
        clearProblem()
        viewModelScope.launch {
            val outcome = withContext(worker) { runCatching { vault.inspect(drive.remote()) } }
            busy = false
            val failure = outcome.exceptionOrNull() as? OpenException
            when {
                failure != null -> problem = openProblem(failure.failure)
                outcome.isFailure -> problem = Problem.DriveUnavailable
                outcome.getOrNull() == null -> problem = Problem.NoVaultInDrive
                else -> foundInDrive = true
            }
        }
    }

    /** Download the vault found in Drive; the person then unlocks it with the password and the Secret Key. */
    fun openFromDrive() {
        if (busy || !foundInDrive) return
        busy = true
        clearProblem()
        viewModelScope.launch {
            val outcome =
                withContext(worker) { runCatching { vault.openFromRemote(drive.remote(), drive.syncState()) } }
            busy = false
            val failure = outcome.exceptionOrNull()
            if (failure == null) {
                foundInDrive = false
                sync.enabled = true
                syncEnabled = true
                throttle = withContext(worker) { throttleStore.load() }
                needsSecretKey = true
                typedSecretKey = ""
                offerQuickAfterUnlock = true
                screen = Screen.Unlock
            } else {
                problem = openProblem((failure as? OpenException)?.failure ?: OpenFailure.Failed)
            }
        }
    }

    /** No vault in Drive: make a new one here and keep it in this Drive. */
    fun createInDrive() {
        keepInDrive = true
        beginCreation()
    }

    /** Sign in to Google from the vault screen, to turn Drive sync on. */
    fun turnOnDriveSync(result: android.content.Intent?) {
        systemScreenClosed()
        drive.complete(result) { failure ->
            if (failure == null) {
                beginDriveSync()
            } else {
                syncLine = SyncLine.Attention
                syncProblem = SyncProblem.SignIn
            }
        }
    }

    /** The intent for [turnOnDriveSync], or null when the build has no Google client. */
    fun driveSignInIntentForSync(): android.content.Intent? =
        if (drive.configured && !removedFromVault) drive.authorizationIntent() else null

    /** Mirror the vault with Drive now, or as soon as the sync that is running ends. */
    fun requestSync(confirmReupload: Boolean = false) {
        if (!sync.enabled || session == null) return
        if (syncRunning) {
            syncAgain = true
            return
        }
        syncRunning = true
        syncJob =
            viewModelScope.launch {
                syncLine = SyncLine.Syncing
                try {
                    var again: Boolean
                    var confirm = confirmReupload
                    do {
                        syncAgain = false
                        val result = withContext(worker) { sync.run(confirm) }
                        confirm = false
                        again = syncAgain
                        applySyncResult(result)
                    } while (again && session != null && sync.enabled)
                } finally {
                    if (syncJob === coroutineContext[Job]) syncRunning = false
                }
            }
    }

    private suspend fun applySyncResult(result: SyncResult) {
        if (syncVerifying && !(result is SyncResult.Problem && result.problem == SyncProblem.ForeignVault)) {
            // The first sync reached Drive's answer (or could not reach Drive): the vault is kept there now.
            syncVerifying = false
            syncEnabled = true
            startAutoSync()
        }
        when (result) {
            is SyncResult.Done -> {
                failures = 0
                syncProblem = null
                lastSyncMs = clock()
                if (result.pulled > 0) browser?.reload()
                if (leaveDriveIfRemoved()) return
                syncLine = SyncLine.Synced
                viewModelScope.launch {
                    kotlinx.coroutines.delay(SYNCED_VISIBLE_MS)
                    if (syncLine == SyncLine.Synced && !syncRunning) syncLine = SyncLine.None
                }
            }

            is SyncResult.Problem -> {
                if (result.problem == SyncProblem.ForeignVault) {
                    driveHoldsOtherVault()
                    return
                }
                failures++
                syncProblem = result.problem
                syncLine = if (result.problem == SyncProblem.Offline) SyncLine.Offline else SyncLine.Attention
            }
        }
    }

    /** Drive holds another vault: sync goes off (the engine merged nothing) and the screens say so. */
    private fun driveHoldsOtherVault() {
        syncVerifying = false
        sync.enabled = false
        syncEnabled = false
        autoSyncJob?.cancel()
        syncAgain = false
        syncLine = SyncLine.None
        syncProblem = null
        failures = 0
        accountEmail = null
        // Said once, on the Sync page, and gone when the page is left; the vault list stays quiet.
        if (settingsPage == SettingsPage.Sync) settingsNotice = SettingsNotice.SyncForeign
    }

    /** Sync again every few minutes while the vault is open, backing off after failures. */
    private fun startAutoSync() {
        autoSyncJob?.cancel()
        autoSyncJob =
            viewModelScope.launch {
                while (true) {
                    val wait = if (failures == 0) syncIntervalSecs() else syncBackoffSecs((failures - 1).toUInt())
                    kotlinx.coroutines.delay(wait.toLong() * 1000)
                    requestSync()
                }
            }
    }

    /** True once the vault has removed this phone. It no longer syncs, and nothing here offers to turn sync on. */
    val removedFromVault: Boolean get() = browser?.removedAtMs != null

    /**
     * The vault removed this phone: stop syncing, sign out of Google and forget what this phone kept of the Drive copy.
     * The encrypted copy in Drive stays, and so does the readable vault on this phone. True when this changed anything.
     */
    private fun leaveDriveIfRemoved(): Boolean {
        if (!removedFromVault || !(sync.enabled || drive.signedIn)) return false
        sync.enabled = false
        syncEnabled = false
        syncVerifying = false
        autoSyncJob?.cancel()
        syncJob?.cancel()
        syncRunning = false
        syncLine = SyncLine.None
        syncProblem = null
        failures = 0
        viewModelScope.launch {
            withContext(worker) {
                drive.signOut()
                drive.forgetSyncState()
            }
            accountEmail = null
        }
        return true
    }

    /** Turn Drive sync back on without asking Google again, when this phone is still signed in. False when it is not. */
    fun resumeDriveSync(): Boolean {
        if (removedFromVault || !sync.signedIn) return false
        settingsNotice = null
        beginDriveSync()
        return true
    }

    /** Turn sync on and run the first sync; the synced controls appear once Drive proved to be usable. */
    private fun beginDriveSync() {
        sync.enabled = true
        syncProblem = null
        if (session == null) {
            syncEnabled = true
            startAutoSync()
            return
        }
        syncVerifying = true
        requestSync()
    }

    /** Stop syncing with Drive on this phone. The copy in Drive stays, and so does the Google sign-in. */
    fun stopSync() {
        syncVerifying = false
        sync.enabled = false
        syncEnabled = false
        autoSyncJob?.cancel()
        syncJob?.cancel()
        syncRunning = false
        syncLine = SyncLine.None
        syncProblem = null
        failures = 0
        settingsNotice = SettingsNotice.SyncStopped
    }

    /** Open a Settings page, or go back to the Vault tab with null. */
    fun showSettings(page: SettingsPage?) {
        settingsPage = page
        settingsNotice = null
        deleteDriveTyped = null
        deleteDriveProblem = null
        keyReveal.hideAll()
        addDevice?.end()
        addDevice = null
        devices = null
        health = null
        importer?.drop()
        importer = null
        exporter = null
        settingsDialog = null
        dropCredentialModels()
        if (page == SettingsPage.ChangePassword) openChangePassword()
        if (page == SettingsPage.RecoveryKey) openRecoveryKey()
        if (page == SettingsPage.Biometric) viewModelScope.launch { refreshQuick() }
        if (page == SettingsPage.Import) openImport()
        if (page == SettingsPage.Export) openExport()
        if (page == SettingsPage.Sync) loadAccount()
        if (page == SettingsPage.Devices) openDevices()
        if (page == SettingsPage.Health) openHealth()
        if (page == SettingsPage.Security) {
            viewModelScope.launch {
                keepsSecretKey = withContext(worker) { vault.keepsSecretKey() }
                hasRecoveryKey = withContext(worker) { vault.hasRecoveryKey() }
                refreshQuick()
            }
        }
    }

    private fun dropCredentialModels() {
        passwordChange?.wipe()
        passwordChange = null
        recoveryKeySettings?.wipe()
        recoveryKeySettings = null
    }

    private fun openChangePassword() {
        val open = session ?: return
        viewModelScope.launch {
            val keeps = withContext(worker) { vault.keepsSecretKey() }
            if (settingsPage == SettingsPage.ChangePassword) {
                passwordChange = PasswordChangeModel(vault, open, keeps, worker)
            }
        }
    }

    private fun openRecoveryKey() {
        val open = session ?: return
        viewModelScope.launch {
            val keeps = withContext(worker) { vault.keepsSecretKey() }
            if (settingsPage == SettingsPage.RecoveryKey) {
                recoveryKeySettings =
                    RecoveryKeySettingsModel(
                        vault,
                        open,
                        keeps,
                        storage = ::storageLabel,
                        today = ::todayText,
                        worker = worker,
                        onChanged = { requestSync() },
                    )
            }
        }
    }

    /** The password was changed: ask Drive to carry the new `vault.json` to the other devices. */
    fun passwordChanged() {
        requestSync()
        viewModelScope.launch { refreshQuick() }
    }

    private fun storageLabel(): String = if (sync.enabled) "Google Drive" else "This phone"

    private fun todayText(): String =
        java.time.Instant
            .ofEpochMilli(clock())
            .atZone(java.time.ZoneOffset.UTC)
            .toLocalDate()
            .toString()

    /** Open the Add device sheet: it makes an invite in Drive and waits for the new device. */
    fun openAddDevice() {
        val open = session ?: return
        addDevice?.end()
        val model =
            AddDeviceModel(
                scope = viewModelScope,
                session = open,
                openRemote = { if (sync.enabled && drive.signedIn) drive.remote() else null },
                local = { vault.openStore() },
                keptSecretKey = { vault.keptSecretKey() },
                presence = { presence },
                worker = worker,
                onAdded = { requestSync() },
            )
        addDevice = model
        viewModelScope.launch { model.start() }
    }

    /** The sheet was closed, or the vault locked: take the invite out of Drive. */
    fun closeAddDevice() {
        val model = addDevice ?: return
        addDevice = null
        model.end()
        val list = devices ?: return
        viewModelScope.launch { list.reload(withContext(worker) { vault.keepsSecretKey() }) }
    }

    private fun openDevices() {
        val open = session ?: return
        val model =
            DevicesModel(open, nicknames, vault.revoker(open), worker, onRevoked = { requestSync() })
        devices = model
        viewModelScope.launch {
            val keeps = withContext(worker) { vault.keepsSecretKey() }
            model.reload(keeps)
        }
    }

    private fun openImport() {
        val writer = editor ?: return
        importer = ImportModel(writer, worker) { browser?.refresh() }
    }

    private fun openExport() {
        val open = session ?: return
        val list = browser ?: return
        exporter = ExportModel(open, list, worker)
    }

    /** Picked in the Appearance dialog. */
    fun chooseAppearance(chosen: Appearance) {
        appSettings.appearance = chosen
        appearance = chosen
        settingsDialog = null
    }

    /** Picked in the Auto-lock dialog. */
    fun chooseAutoLock(chosen: AutoLock) {
        appSettings.autoLock = chosen
        autoLock = chosen
        settingsDialog = null
    }

    fun showDialog(dialog: SettingsDialog?) {
        settingsDialog = dialog
    }

    /** A screen outside this app (a file picker, the screen lock check) is about to open: leaving is not a reason to lock at once. */
    fun systemScreenOpening() {
        systemScreenOpen = true
    }

    fun systemScreenClosed() {
        systemScreenOpen = false
    }

    /** The app left the screen. With "Immediately" the vault locks now, unless the person is in a picker or check of ours. */
    fun appStopped() {
        if (screen != Screen.Home) return
        leftAtMs = clock()
        leftForSystemScreen = systemScreenOpen
        if (autoLock == AutoLock.Immediately && !systemScreenOpen) lock()
    }

    /** The app is back: lock when it was away longer than the auto-lock time. */
    fun appStarted() {
        resumes++
        val left = leftAtMs ?: return
        leftAtMs = null
        if (screen != Screen.Home) return
        // Coming back from a picker of ours is not "immediately": it gets the shortest timed delay.
        val setting = if (leftForSystemScreen && autoLock == AutoLock.Immediately) AutoLock.OneMinute else autoLock
        if (setting.locksAfter(left, clock())) lock()
    }

    private fun openHealth() {
        val open = session ?: return
        val model = PasswordHealthModel(open, breachService, clock, worker)
        health = model
    }

    /** Show the kept account at once, then ask Drive which account it is, so a changed account shows too. */
    private fun loadAccount() {
        if (!drive.configured || !sync.signedIn) {
            accountEmail = null
            return
        }
        viewModelScope.launch {
            val kept = withContext(worker) { drive.accountEmail }
            if (settingsPage == SettingsPage.Sync) accountEmail = kept
            val fresh = withContext(worker) { drive.refreshAccountEmail() }
            if (settingsPage == SettingsPage.Sync) accountEmail = fresh
        }
    }

    /** Show the Secret Key for a few seconds, or mask it now. */
    fun toggleSecretKey() {
        if (keyReveal.isShown(SECRET_KEY_FIELD)) keyReveal.hide(SECRET_KEY_FIELD) else keyReveal.show(SECRET_KEY_FIELD)
    }

    /** Back from a Settings page: a sub page returns to Settings, Settings returns to the Vault tab. */
    fun settingsBack() {
        val inRecovery = recoveryKeySettings
        if (settingsPage == SettingsPage.RecoveryKey && inRecovery?.back() == true) return
        val parent =
            when (settingsPage) {
                SettingsPage.Main -> null
                SettingsPage.ChangePassword, SettingsPage.RecoveryKey -> SettingsPage.Security
                else -> SettingsPage.Main
            }
        showSettings(parent)
    }

    /** Ask for the typed confirmation before the Drive copy is deleted, or cancel it. */
    fun askDeleteDrive(asking: Boolean) {
        if (deleteDriveBusy) return
        deleteDriveTyped = if (asking) "" else null
        deleteDriveProblem = null
    }

    fun typeDeleteDrive(text: String) {
        if (deleteDriveBusy) return
        deleteDriveTyped = text
        deleteDriveProblem = null
    }

    /** Whether what was typed is the phrase that allows deleting the Drive copy. */
    val deleteDriveConfirmed: Boolean get() = deleteRemoteConfirmed(deleteDriveTyped.orEmpty())

    /** Delete this vault's copy in Google Drive, then stop syncing here. Never the copy on this phone. */
    fun deleteDriveCopy() {
        val typed = deleteDriveTyped ?: return
        if (deleteDriveBusy || !deleteRemoteConfirmed(typed)) return
        deleteDriveBusy = true
        deleteDriveProblem = null
        viewModelScope.launch {
            try {
                when (val result = withContext(worker) { sync.deleteDriveCopy(typed) }) {
                    is DeleteResult.Deleted -> {
                        syncEnabled = false
                        autoSyncJob?.cancel()
                        syncJob?.cancel()
                        syncRunning = false
                        syncLine = SyncLine.None
                        syncProblem = null
                        failures = 0
                        lastSyncMs = null
                        deleteDriveTyped = null
                        settingsNotice = SettingsNotice.DriveCopyDeleted
                    }

                    is DeleteResult.Problem -> {
                        deleteDriveProblem = result.problem
                    }
                }
            } finally {
                deleteDriveBusy = false
            }
        }
    }

    /**
     * The Secret Key as a PDF to save or print, or null when this phone does not keep the Secret Key. The bytes hold
     * the Secret Key: write them only where the person chose.
     */
    suspend fun secretKeyPdf(): ByteArray? {
        val created = todayText()
        val storage = storageLabel()
        return withContext(worker) { vault.secretKeyKit(storage, created) }
    }

    /**
     * The Secret Key of the vault being made, as a PDF to save or print on the "Your Secret Key" step (FIG-399). The
     * bytes hold the Secret Key: write them only where the person chose, and never log them.
     */
    suspend fun pendingSecretKeyPdf(): ByteArray? {
        val made = pending ?: return null
        val created = todayText()
        val storage = if (keepInDrive) "Google Drive" else "This phone"
        return withContext(worker) { runCatching { vault.pendingSecretKeyKit(made, storage, created) }.getOrNull() }
    }

    /** The screen tells the model how saving or printing the PDF went. */
    fun kitDone(saved: Boolean) {
        settingsNotice = if (saved) SettingsNotice.KitSaved else SettingsNotice.KitFailed
    }

    /** From the found vault to joining it with a code shown on a trusted device. */
    fun beginJoin() {
        if (!foundInDrive) return
        clearProblem()
        screen = Screen.PairCode
    }

    /** A scanned QR code: only a pairing code is taken, and it fills the field in its canonical spelling. */
    fun pairFromScan(scanned: String) {
        val text = scanned.trim()
        if (!inviteCodeIsValid(text)) {
            scanFailed()
            return
        }
        codeInput = runCatching { inviteCodeCanonical(text) }.getOrDefault(text)
        clearProblem()
    }

    /** The scanner opened and read a QR code that is not a pairing code. */
    fun scanFailed() {
        problem = Problem.NotAPairingQr
    }

    /** The scanner could not start at all (Google's scanner is missing and could not be fetched). */
    fun scannerUnavailable() {
        problem = Problem.ScannerUnavailable
    }

    /** Ask to join: stores a request in Drive, then waits for the trusted device to approve it. */
    fun askToJoin() {
        if (busy) return
        val code = codeInput.trim()
        if (code.isEmpty() || passwordInput.text.isEmpty()) return
        if (!inviteCodeIsValid(code)) {
            problem = Problem.InvalidCode
            return
        }
        val kept = pairing
        if (kept != null) {
            clearProblem()
            pollJob?.cancel()
            pollJob = viewModelScope.launch { finishPairing(kept) }
            return
        }
        busy = true
        clearProblem()
        viewModelScope.launch {
            val outcome =
                withContext(worker) { runCatching { vault.beginPairing(code, drive.remote(), drive.syncState()) } }
            busy = false
            val started = outcome.getOrNull()
            if (started == null) {
                problem = openProblem((outcome.exceptionOrNull() as? OpenException)?.failure ?: OpenFailure.Failed)
            } else {
                pairing = started
                fingerprint = started.fingerprint
                screen = Screen.PairWait
                startPolling(started)
            }
        }
    }

    private fun startPolling(waiting: Pairing) {
        pollJob?.cancel()
        pollJob =
            viewModelScope.launch {
                while (true) {
                    val check = withContext(worker) { runCatching { waiting.answered() } }
                    val signedOut = (check.exceptionOrNull() as? OpenException)?.failure == OpenFailure.SignIn
                    if (signedOut) {
                        pairing = null
                        screen = Screen.PairCode
                        problem = Problem.DriveSignInNeeded
                        return@launch
                    }
                    val answered = check.getOrDefault(false)
                    if (answered) {
                        finishPairing(waiting)
                        return@launch
                    }
                    kotlinx.coroutines.delay(POLL_MS)
                }
            }
    }

    private suspend fun finishPairing(waiting: Pairing) {
        busy = true
        val joined = withContext(worker) { runCatching { waiting.finish(password) } }
        val failure = joined.exceptionOrNull()
        if (failure != null) {
            busy = false
            val reason = (failure as? OpenException)?.failure ?: OpenFailure.Failed
            if (reason != OpenFailure.WrongPassword) pairing = null
            screen = Screen.PairCode
            problem = openProblem(reason)
            return
        }
        sync.enabled = true
        syncEnabled = true
        val opened = withContext(worker) { runCatching { vault.unlock(password) } }.getOrNull()
        busy = false
        pairing = null
        if (opened == null) {
            // Joined, but opening failed: the normal unlock screen takes over.
            needsSecretKey = false
            clearSecrets()
            screen = Screen.Unlock
        } else {
            val chosen = password
            clearSecrets()
            openVault(opened)
            onboardingPassword = chosen
            offerQuickOnboarding()
        }
    }

    fun cancelPairing() {
        pollJob?.cancel()
        pairing = null
        busy = false
        clearProblem()
        screen = Screen.PairCode
    }

    private fun openProblem(failure: OpenFailure): Problem =
        when (failure) {
            OpenFailure.InvalidCode -> Problem.InvalidCode
            OpenFailure.AlreadyAnswered -> Problem.AlreadyAnswered
            OpenFailure.JoinFailed -> Problem.JoinFailed
            OpenFailure.WrongPassword -> Problem.JoinWrongPassword
            else -> openProblemOf(failure)
        }

    private fun openProblemOf(failure: OpenFailure): Problem =
        when (failure) {
            OpenFailure.NoVault -> Problem.NoVaultInDrive
            OpenFailure.SignIn -> Problem.DriveSignInNeeded
            OpenFailure.Offline -> Problem.DriveUnavailable
            OpenFailure.Damaged -> Problem.DriveDamaged
            else -> Problem.CouldNotOpen
        }

    fun beginCreation() {
        clearProblem()
        screen = Screen.CreatePassword
    }

    fun back() {
        if (busy) return
        clearProblem()
        when (screen) {
            Screen.PairCode -> {
                pairing = null
                codeInput = ""
                passwordInput.clearText()
                screen = Screen.Existing
            }

            Screen.PairWait -> {
                cancelPairing()
            }

            Screen.CreatePassword, Screen.Existing -> {
                keepInDrive = false
                foundInDrive = false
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

            Screen.Forgot -> {
                if (forgot?.back() == true) return
                forgot?.wipe()
                forgot = null
                screen = Screen.Unlock
            }

            else -> {
                return
            }
        }
    }

    /** "Forgot password?" on the unlock screen: say whether the vault has a Recovery Key. */
    fun showForgot() {
        if (busy) return
        clearProblem()
        hasRecoveryKey = null
        forgot = ForgotModel(vault, ::storageLabel, ::todayText, worker)
        screen = Screen.Forgot
        viewModelScope.launch { hasRecoveryKey = withContext(worker) { vault.hasRecoveryKey() } }
    }

    /**
     * The Recovery Key opened the vault, a new password and Secret Key were chosen and the new key was saved and
     * checked: the vault is open with them. Everything that belonged to the old credentials is gone.
     */
    fun recoveryFinished(opened: VaultSession) {
        forgot = null
        throttle = PasswordThrottle()
        viewModelScope.launch {
            withContext(worker) { throttleStore.save(throttle) }
            needsSecretKey = false
            refreshQuick()
        }
        clearSecrets()
        openVault(opened)
    }

    /**
     * Forget the vault on this phone (Settings > Remove this vault). The synced copies stay where they are; the vault
     * can be opened here again with the Secret Key and the password.
     */
    fun removeVault() {
        settingsDialog = null
        viewModelScope.launch {
            sync.enabled = false
            syncEnabled = false
            closeVault(askAgain = false)
            val removed = withContext(worker) { runCatching { vault.removeFromThisPhone() }.isSuccess }
            if (removed) {
                withContext(worker) {
                    drive.signOut()
                    drive.forgetSyncState()
                }
                throttle = PasswordThrottle()
                withContext(worker) { throttleStore.save(throttle) }
                needsSecretKey = false
                offerQuickAfterUnlock = false
                forgot = null
                screen = Screen.Welcome
            } else {
                problem = Problem.CouldNotRemove
            }
        }
    }

    /**
     * Settings > Remove this vault > Delete everywhere (FIG-401): after the typed confirmation, delete the encrypted copy
     * in Google Drive (when this phone uses it), then forget the vault on this phone. Nothing is removed from the phone
     * unless the Drive copy went first.
     */
    fun deleteEverywhere() {
        val typed = deleteDriveTyped ?: return
        if (deleteDriveBusy || !deleteRemoteConfirmed(typed)) return
        deleteDriveBusy = true
        deleteDriveProblem = null
        viewModelScope.launch {
            try {
                val inDrive = withContext(worker) { sync.signedIn }
                val result =
                    if (inDrive) withContext(worker) { sync.deleteDriveCopy(typed) } else DeleteResult.Deleted(0)
                when (result) {
                    is DeleteResult.Deleted -> {
                        deleteDriveTyped = null
                        removeVault()
                    }

                    is DeleteResult.Problem -> {
                        deleteDriveProblem = result.problem
                    }
                }
            } finally {
                deleteDriveBusy = false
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
                val chosen = password
                clearSecrets()
                if (keepInDrive) {
                    sync.enabled = true
                    syncEnabled = true
                }
                keepInDrive = false
                openVault(opened, landing = Screen.Recovery)
                beginOnboardingRecovery(opened, chosen)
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
            val result = withContext(worker) { runCatching { vault.unlockKeeping(password, typed) } }
            busy = false
            val opened = result.getOrNull()
            if (opened == null) {
                unlockFailed(result.exceptionOrNull())
            } else {
                throttle = throttle.recordSuccess()
                withContext(worker) { throttleStore.save(throttle) }
                clearSecrets()
                openVault(opened.session)
                // The offer belongs to the end of onboarding, not to every password login (FIG-398).
                if (offerQuickAfterUnlock) offerQuickUnlock(opened.key) else opened.key.close()
                offerQuickAfterUnlock = false
            }
        }
    }

    /** The unlock screen is in front: ask for the fingerprint, unless the person already chose the password form. */
    fun quickUnlockIfNotDeclined() {
        if (!quickFellBack) quickUnlock()
    }

    /** Ask for the fingerprint and open the vault with it. Starts by itself on the unlock screen. */
    fun quickUnlock() {
        val fingerprint = gate
        val ids = vault.quickUnlockIds()
        if (busy || quickPrompting || !quickOn || fingerprint == null || ids == null || quick == null) return
        // The system fingerprint prompt is showing, not an unlock: busy (the "Unlocking" row) starts once it opens.
        quickPrompting = true
        quickFellBack = false
        clearProblem()
        viewModelScope.launch {
            val result = quick.open(fingerprint, ids.first, ids.second)
            quickPrompting = false
            when (result) {
                is QuickOpen.Opened -> {
                    busy = true
                    val opened = withContext(worker) { runCatching { vault.unlockWith(result.key) } }
                    result.key.close()
                    busy = false
                    val session = opened.getOrNull()
                    if (session != null) {
                        clearSecrets()
                        openVault(session)
                    } else if (opened.wrongCredentials()) {
                        // The key no longer opens the vault: the password or Secret Key changed somewhere else.
                        withContext(worker) { quick.turnOff(ids.first) }
                        changeQuickOn(false)
                        quickEnded = QuickEnd.Damaged
                    } else {
                        problem = Problem.Unreadable
                    }
                }

                is QuickOpen.Ended -> {
                    busy = false
                    changeQuickOn(false)
                    quickEnded = result.why
                }

                QuickOpen.Cancelled, QuickOpen.NotOn -> {
                    busy = false
                    quickFellBack = true
                }
            }
        }
    }

    private fun Result<VaultSession>.wrongCredentials() =
        (exceptionOrNull() as? UnlockException)?.failure == UnlockFailure.WrongCredentials

    /** "Use password" on the quiet unlock screen: show the password form. */
    fun showPasswordForm() {
        quickFellBack = true
    }

    fun clearQuickEnded() {
        quickEnded = null
    }

    /** True when this phone can do fingerprint unlock at all (a strong biometric is enrolled). */
    fun quickAvailable(): Boolean = quick != null && gate?.available() == true

    private fun offerQuickUnlock(key: UnlockKey) {
        val ids = vault.quickUnlockIds()
        if (quick == null || ids == null || quickOn || !quickAvailable() || quick.declined(ids.first)) {
            key.close()
            return
        }
        pendingKey = key
        quickOffer = true
    }

    /** The Recovery Key step: the vault is stored and open behind it; the model knows the password just chosen. */
    private fun beginOnboardingRecovery(
        opened: VaultSession,
        chosen: String,
    ) {
        onboardingPassword = chosen
        onboardingRecovery =
            RecoveryKeySettingsModel(
                vault,
                opened,
                keepsSecretKey = true,
                storage = ::storageLabel,
                today = ::todayText,
                worker = worker,
                onChanged = { requestSync() },
                knownPassword = chosen,
            )
    }

    /**
     * The Recovery Key step ended (skipped, or turned on): the vault opens. The fingerprint offer comes now, the one
     * prompt of the end of onboarding. AutoFill has no prompt of its own, it stays a row in Settings, so the two never
     * stack.
     */
    fun finishOnboarding() {
        onboardingRecovery?.wipe()
        onboardingRecovery = null
        screen = Screen.Home
        offerQuickOnboarding()
    }

    private fun offerQuickOnboarding() {
        val ids = vault.quickUnlockIds()
        if (quick == null || ids == null || quickOn || !quickAvailable() || quick.declined(ids.first)) {
            onboardingPassword = null
            return
        }
        quickOffer = true
    }

    fun answerQuickOffer(accept: Boolean) {
        val key = pendingKey
        pendingKey = null
        val chosen = onboardingPassword
        onboardingPassword = null
        quickOffer = false
        val ids = vault.quickUnlockIds()
        if (!accept) {
            key?.close()
            if (ids != null) viewModelScope.launch { withContext(worker) { quick?.decline(ids.first) } }
            return
        }
        viewModelScope.launch {
            val unlockKey = key ?: chosen?.let { keyFromPassword(it) }
            if (unlockKey == null) {
                settingsNotice = SettingsNotice.QuickFailed
                return@launch
            }
            turnOnQuick(unlockKey)
            unlockKey.close()
        }
    }

    /** The unlock key for the password just chosen, made when fingerprint unlock is accepted at the end of onboarding. */
    private suspend fun keyFromPassword(chosen: String): UnlockKey? =
        withContext(worker) {
            runCatching { vault.unlockKeeping(chosen) }
                .getOrNull()
                ?.let { unlocked ->
                    unlocked.session.close()
                    unlocked.key
                }
        }

    private suspend fun turnOnQuick(key: UnlockKey): QuickOn {
        val fingerprint = gate
        val ids = vault.quickUnlockIds()
        if (quick == null || fingerprint == null || ids == null) return QuickOn.Failed
        val done = quick.turnOn(fingerprint, key, ids.first, ids.second)
        changeQuickOn(done == QuickOn.Done)
        settingsNotice =
            when (done) {
                QuickOn.Done -> SettingsNotice.QuickOn
                QuickOn.NotHardware -> SettingsNotice.QuickNotHardware
                QuickOn.Failed -> SettingsNotice.QuickFailed
                QuickOn.Cancelled -> null
            }
        return done
    }

    fun turnOffQuick() {
        val ids = vault.quickUnlockIds() ?: return
        viewModelScope.launch {
            withContext(worker) { quick?.turnOff(ids.first) }
            changeQuickOn(false)
            settingsNotice = SettingsNotice.QuickOff
        }
    }

    /** Settings: turning it on needs the password once, to make the unlock key. */
    fun askTurnOnQuick(ask: Boolean) {
        quickAsking = ask
        quickAskProblem = null
        quickPasswordInput.clearText()
    }

    fun confirmTurnOnQuick() {
        val typed = quickPasswordInput.text.toString()
        if (quickAskBusy || typed.isEmpty()) return
        val now = clock()
        if (throttle.isPaused(now)) {
            quickAskProblem = QuickProblem.Paused
            return
        }
        quickAskBusy = true
        quickAskProblem = null
        viewModelScope.launch {
            val result = withContext(worker) { runCatching { vault.unlockKeeping(typed, null) } }
            val unlocked = result.getOrNull()
            if (unlocked == null) {
                throttle = throttle.recordFailure(clock())
                withContext(worker) { throttleStore.save(throttle) }
                quickAskProblem = QuickProblem.WrongPassword
            } else {
                unlocked.session.close()
                throttle = throttle.recordSuccess()
                withContext(worker) { throttleStore.save(throttle) }
                quickPasswordInput.clearText()
                quickAsking = false
                turnOnQuick(unlocked.key)
                unlocked.key.close()
            }
            quickAskBusy = false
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

    private fun openVault(
        opened: VaultSession,
        landing: Screen = Screen.Home,
    ) {
        session = opened
        val opening = VaultBrowser(opened, vault.log())
        browser = opening
        live.browser = opening
        editor =
            vault.editor(opened) { path ->
                opening.didWrite(path)
                requestSync()
                sync.noteChange()
            }
        live.editor = editor
        screen = landing
        reloadJob =
            viewModelScope.launch {
                opening.reload()
                leaveDriveIfRemoved()
            }
        if (sync.enabled) {
            requestSync()
            startAutoSync()
        }
    }

    fun pickKind(picking: Boolean) {
        pickingKind = picking
    }

    fun startNew(kind: ItemKind) {
        pickingKind = false
        saveFailure = null
        draft = ItemDraft.new(kind).also { draftAtStart = it }
        confirmingDiscard = false
    }

    fun startEdit() {
        val item = selectedId?.let { browser?.item(it) } ?: return
        saveFailure = null
        draft = ItemDraft.editing(item).also { draftAtStart = it }
        confirmingDiscard = false
    }

    fun changeDraft(change: (ItemDraft) -> ItemDraft) {
        draft = draft?.let(change)
        saveFailure = null
    }

    /** The draft as the form opened, to tell whether anything was changed. */
    private var draftAtStart: ItemDraft? = null

    /** The "Discard your changes?" dialog is showing over the form. */
    var confirmingDiscard by mutableStateOf(false)
        private set

    /** Close the form, but ask first when something was typed (X, system Back and the back gesture all come here). */
    fun requestCancelEdit() {
        if (saving) return
        val now = draft
        val start = draftAtStart
        if (now != null && start != null && !now.sameEditsAs(start)) confirmingDiscard = true else cancelEdit()
    }

    fun keepEditing() {
        confirmingDiscard = false
    }

    fun cancelEdit() {
        draft = null
        draftAtStart = null
        confirmingDiscard = false
        saveFailure = null
    }

    /** Write the draft as a new item, or as the changes to the item it edits. */
    fun save() {
        val current = draft ?: return
        val writer = editor ?: return
        if (saving || current.problem != null) return
        saving = true
        saveFailure = null
        viewModelScope.launch {
            val result =
                withContext(
                    worker,
                ) { attempt { if (current.isNew) writer.create(current) else writer.update(current) } }
            saving = false
            if (result == null) {
                browser?.refresh()
                draft = null
            } else {
                saveFailure = result
            }
        }
    }

    fun askDelete(asking: Boolean) {
        if (asking) saveFailure = null
        confirmingDelete = asking
    }

    fun confirmDelete() {
        val id = selectedId ?: return
        confirmingDelete = false
        runEdit({ it.delete(id) }) { closeItem() }
    }

    fun restore(id: String) = runEdit({ it.restore(id) })

    fun showDeleted(showing: Boolean) {
        saveFailure = null
        showingDeleted = showing
    }

    private fun runEdit(
        change: (VaultEditor) -> Unit,
        onSuccess: () -> Unit = {},
    ) {
        val writer = editor ?: return
        saveFailure = null
        viewModelScope.launch {
            saveFailure = withContext(worker) { attempt { change(writer) } }
            browser?.refresh()
            if (saveFailure == null) onSuccess()
        }
    }

    /** Run an edit and say how it failed, or null when it worked. */
    private fun attempt(edit: () -> Unit): EditFailure? =
        try {
            edit()
            null
        } catch (failure: EditException) {
            failure.failure
        } catch (_: Exception) {
            EditFailure.Rejected
        }

    fun openItem(id: String) {
        val open = session ?: return
        reveal?.hideAll()
        reveal = SecretReveal({ field -> open.revealField(id, field) })
        selectedId = id
    }

    /** Copy the main secret of [item] from the list (the swipe action), as the detail screen would; nothing is shown. */
    fun copyListSecret(item: VaultItem) {
        val open = session ?: return
        val field = item.copyableSecretField ?: return
        val value = runCatching { open.revealField(item.id, field) }.getOrNull() ?: return
        copier.copy(value, item.id + field)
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
    fun lock() = closeVault(askAgain = true)

    private fun closeVault(askAgain: Boolean) {
        reloadJob?.cancel()
        reloadJob = null
        draft = null
        saveFailure = null
        pickingKind = false
        confirmingDelete = false
        showingDeleted = false
        settingsPage = null
        settingsNotice = null
        if (syncVerifying) {
            // Locked mid-check: the first sync is dropped with the session; sync stays on and shows as such.
            syncVerifying = false
            syncEnabled = sync.enabled
        }
        closeAddDevice()
        devices = null
        health = null
        importer?.drop()
        importer = null
        exporter = null
        settingsDialog = null
        dropCredentialModels()
        systemScreenOpen = false
        keyReveal.hideAll()
        accountEmail = null
        deleteDriveTyped = null
        deleteDriveProblem = null
        deleteDriveBusy = false
        keepsSecretKey = false
        quickOffer = false
        onboardingRecovery?.wipe()
        onboardingRecovery = null
        onboardingPassword = null
        quickFellBack = false
        quickAsking = false
        quickPasswordInput.clearText()
        pendingKey?.close()
        pendingKey = null
        editor = null
        closeItem()
        copier.clearNow()
        browser = null
        closeSession()
        clearSecrets()
        needsSecretKey = false
        screen = Screen.Unlock
        viewModelScope.launch {
            if (askAgain) needsSecretKey = !withContext(worker) { vault.keepsSecretKey() }
            refreshQuick()
        }
    }

    fun clearProblem() {
        problem = null
    }

    private fun clearSecrets() {
        passwordInput.clearText()
        confirmationInput.clearText()
        verification = ""
        typedSecretKey = ""
        codeInput = ""
        secretKeyShown = false
    }

    private fun closeSession() {
        autoSyncJob?.cancel()
        syncJob?.cancel()
        syncRunning = false
        syncLine = SyncLine.None
        reloadJob?.cancel()
        reloadJob = null
        live.browser = null
        live.editor = null
        session?.close()
        session = null
    }

    override fun onCleared() {
        pollJob?.cancel()
        copier.clearNow()
        closeSession()
        pending = null
        pendingKey?.close()
        pendingKey = null
    }
}

/** How often a join in progress looks for the trusted device's answer. */
private const val POLL_MS = 3_000L

/** How long "Synced" stays on screen after a sync finished. */
private const val SYNCED_VISIBLE_MS = 3_000L

/** The one field the Secret Key reveal asks for. */
const val SECRET_KEY_FIELD = "secretKey"
