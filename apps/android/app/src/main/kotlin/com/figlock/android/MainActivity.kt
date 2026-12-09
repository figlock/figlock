package com.figlock.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.figlock.android.auth.GoogleSession
import com.figlock.android.theme.FigLockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            FigLockTheme {
                BuildCheckScreen((application as FigLockApp).googleSession)
            }
        }
    }
}

/** The skeleton's only screen: it proves the app builds and links the Rust core. Replaced by FIG-182. */
@Composable
fun BuildCheckScreen(session: GoogleSession) {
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
            GoogleCheck(session)
        }
    }
}

/** The sign-in spike's controls (FIG-182): sign in, then force a refresh and ask Drive. Replaced by onboarding. */
@Composable
private fun GoogleCheck(session: GoogleSession) {
    var signedIn by remember { mutableStateOf(session.signedIn) }
    var status by remember { mutableStateOf(if (signedIn) "Signed in to Google." else "Not signed in.") }
    val scope = rememberCoroutineScope()
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            session.complete(result.data) { failure ->
                signedIn = session.signedIn
                status = if (failure == null) "Signed in to Google." else "Sign-in failed: $failure."
            }
        }
    Button(onClick = { launcher.launch(session.authorizationIntent()) }) { Text("Sign in with Google") }
    Button(
        enabled = signedIn,
        onClick = {
            status = "Checking Drive..."
            scope.launch { status = withContext(Dispatchers.IO) { DriveCheck.run(session) } }
        },
    ) { Text("Refresh token and check Drive") }
    Text(status, style = MaterialTheme.typography.bodyMedium)
}
