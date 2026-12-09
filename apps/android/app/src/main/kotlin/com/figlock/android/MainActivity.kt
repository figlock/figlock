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

class MainActivity : ComponentActivity() {
    private val model: AppViewModel by viewModels {
        viewModelFactory {
            initializer {
                val app = application as FigLockApp
                AppViewModel(app.vault, app.throttleStore)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { FigLockTheme { AppRoot(model) } }
    }
}
