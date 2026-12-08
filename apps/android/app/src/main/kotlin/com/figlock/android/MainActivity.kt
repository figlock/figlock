package com.figlock.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.figlock.android.theme.FigLockTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FigLockTheme {
                BuildCheckScreen()
            }
        }
    }
}

/** The skeleton's only screen: it proves the app builds and links the Rust core. Replaced by FIG-182. */
@Composable
fun BuildCheckScreen() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.build_check_title), style = MaterialTheme.typography.headlineMedium)
            val linked = remember { CoreCheck.password() != null }
            Text(
                stringResource(if (linked) R.string.build_check_linked else R.string.build_check_broken),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
