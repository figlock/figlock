package com.figlock.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.figlock.android.theme.FigLockTheme
import com.figlock.android.ui.ActivityBiometricGate
import com.figlock.android.ui.ActivityPresenceCheck
import com.figlock.android.ui.AppRoot
import com.figlock.android.ui.AppViewModel
import com.figlock.android.vault.Appearance
import com.figlock.android.vault.ClipboardCopier
import com.figlock.android.vault.SystemClipboard

class MainActivity : ComponentActivity() {
    internal val model: AppViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = application as FigLockApp
                AppViewModel(
                    app.vault,
                    app.throttleStore,
                    ClipboardCopier(SystemClipboard(app)),
                    app.drive,
                    app.sync,
                    nicknames = app.deviceNicknames,
                    appSettings = app.appSettings,
                    quick = app.quickUnlock,
                    live = app.liveVault,
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        model.gate = ActivityBiometricGate(this)
        model.presence = ActivityPresenceCheck(this)
        setContent {
            val dark =
                when (model.appearance) {
                    Appearance.System -> isSystemInDarkTheme()
                    Appearance.Light -> false
                    Appearance.Dark -> true
                }
            // The bars follow the app's colors, not the phone's, so a chosen Light or Dark keeps readable icons.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            FigLockTheme(darkTheme = dark) { AppRoot(model) }
        }
    }

    /** Gone from the screen: with auto-lock set to "Immediately" the vault locks now (not when a rotation recreates this). */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.appStopped()
    }

    /** Back on the screen: lock when it was away for longer than the auto-lock time. */
    override fun onStart() {
        super.onStart()
        model.appStarted()
    }

    private companion object {
        val LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }

    override fun onDestroy() {
        model.gate = null
        model.presence = null
        super.onDestroy()
    }
}
