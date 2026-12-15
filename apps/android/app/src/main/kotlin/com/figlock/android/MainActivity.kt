package com.figlock.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.figlock.android.theme.FigLockTheme
import com.figlock.android.ui.AppRoot
import com.figlock.android.ui.AppViewModel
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
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { FigLockTheme { AppRoot(model) } }
    }
}
