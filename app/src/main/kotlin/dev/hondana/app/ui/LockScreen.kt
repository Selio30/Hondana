package dev.hondana.app.ui

import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.LocalActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

const val LOCK_AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** Si el móvil puede pedir huella, cara o PIN. */
fun canLock(activity: FragmentActivity): Boolean =
    BiometricManager.from(activity).canAuthenticate(LOCK_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

/** Pide huella/cara/PIN; [onResult] recibe null si va bien o el mensaje de error. */
fun authenticate(activity: FragmentActivity, title: String, onResult: (String?) -> Unit) {
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(null)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(errString.toString())
        },
    )
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(LOCK_AUTHENTICATORS)
            .build(),
    )
}

/**
 * Tapa la app entera hasta que se desbloquee. Va en su propia ventana, encima de todo: las hojas y los diálogos que se dejaran abiertos
 * también están en la suya, y si no quedarían a la vista y se podrían usar.
 */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val activity = LocalActivity.current as FragmentActivity
    Surface(Modifier.fillMaxSize()) { } // debajo también, para que no se vea nada mientras aparece la ventana
    Dialog(
        // Atrás con la app bloqueada no navega por debajo: la manda al fondo.
        onDismissRequest = { activity.moveTaskToBack(true) },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) { LockContent(activity, onUnlocked) }
}

@Composable
private fun LockContent(activity: FragmentActivity, onUnlocked: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    val unlock = { authenticate(activity, "Desbloquear Hondana") { e -> if (e == null) onUnlocked() else error = e } }
    // Cada vez que se vuelve a la app, no solo la primera.
    LifecycleStartEffect(Unit) {
        unlock()
        onStopOrDispose { }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Default.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.hondana_esta_bloqueada), style = MaterialTheme.typography.titleLarge)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(onClick = unlock) { Text(stringResource(R.string.desbloquear)) }
        }
    }
}
