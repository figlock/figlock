package com.figlock.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable

/** Chooses the screen for the model's state. Screens that show or take secrets block screenshots. */
@Composable
fun AppRoot(model: AppViewModel) {
    val screen = model.screen
    BackHandler(enabled = screen in BACKABLE) { model.back() }
    BackHandler(enabled = screen == Screen.Home && model.draft != null) { model.requestCancelEdit() }
    BackHandler(
        enabled = screen == Screen.Home && model.draft == null && model.settingsPage != null,
    ) { model.settingsBack() }
    BackHandler(
        enabled = screen == Screen.Home && model.draft == null && model.showingDeleted,
    ) { model.showDeleted(false) }
    BackHandler(
        enabled = screen == Screen.Home && model.draft == null && !model.showingDeleted && model.selectedId != null,
    ) { model.closeItem() }
    SecureWindow(enabled = screen != Screen.Loading && screen != Screen.Welcome)
    when (screen) {
        Screen.Loading -> PageScaffold(title = "") { CircularProgressIndicator() }
        Screen.Welcome -> WelcomeScreen(model)
        Screen.CreatePassword -> CreatePasswordScreen(model)
        Screen.SecretKey -> SecretKeyScreen(model)
        Screen.Verify -> VerifyScreen(model)
        Screen.Recovery -> OnboardingRecoveryScreen(model)
        Screen.Existing -> ExistingScreen(model)
        Screen.PairCode -> PairCodeScreen(model)
        Screen.PairWait -> PairWaitScreen(model)
        Screen.Unlock -> UnlockScreen(model)
        Screen.Forgot -> ForgotScreen(model)
        Screen.Home -> HomeScreen(model)
    }
    if (screen == Screen.Home && model.quickOffer) QuickOfferDialog(model)
}

private val BACKABLE =
    setOf(
        Screen.CreatePassword,
        Screen.SecretKey,
        Screen.Verify,
        Screen.Existing,
        Screen.PairCode,
        Screen.PairWait,
        Screen.Forgot,
    )
