package dev.hondana.app.ui.settings

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, vm: SettingsViewModel = koinViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val f = state.form

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Kavita", style = MaterialTheme.typography.titleMedium)
            Field("URL", f.kavitaUrl, "https://kavita.example.com") { v -> vm.edit { it.copy(kavitaUrl = v) } }
            Field("API key", f.kavitaApiKey, secret = true) { v -> vm.edit { it.copy(kavitaApiKey = v) } }

            Text("Suwayomi-server", style = MaterialTheme.typography.titleMedium)
            Field("URL", f.suwayomiUrl, "https://suwayomi.example.com") { v -> vm.edit { it.copy(suwayomiUrl = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("LOGIN" to "Login (simple/UI)", "BASIC_AUTH" to "Basic Auth").forEach { (mode, label) ->
                    FilterChip(f.suwayomiAuth == mode, { vm.edit { it.copy(suwayomiAuth = mode) } }, label = { Text(label) })
                }
            }
            Field("Usuario (vacío si no hay autenticación)", f.suwayomiUser) { v -> vm.edit { it.copy(suwayomiUser = v) } }
            Field("Contraseña", f.suwayomiPassword, secret = true) { v -> vm.edit { it.copy(suwayomiPassword = v) } }

            Button(onClick = { vm.saveAndTest() }, modifier = Modifier.fillMaxWidth()) { Text("Guardar y probar conexión") }

            Text("MyAnimeList", style = MaterialTheme.typography.titleMedium)
            when {
                !state.malConfigured -> Text("Añade mal.clientId=… a local.properties y recompila para activar MAL.")
                state.malLoggedIn -> OutlinedButton(onClick = { vm.malLogout() }) { Text("Cerrar sesión de MAL") }
                else -> Button(onClick = {
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(vm.malAuthUrl()))
                }) { Text("Conectar con MyAnimeList") }
            }

            state.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Field(label: String, value: String, placeholder: String? = null, secret: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}
