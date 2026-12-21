package dev.hondana.app.ui.settings

import android.Manifest
import android.widget.Toast
import androidx.compose.material3.LinearProgressIndicator
import androidx.fragment.app.FragmentActivity
import dev.hondana.app.data.AppLock
import dev.hondana.app.data.Backup
import dev.hondana.app.ui.authenticate
import dev.hondana.app.ui.canLock
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.material3.Switch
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
            // La API key se marca como contraseña para que Bitwarden (u otro gestor) la rellene y guarde.
            Field("API key", f.kavitaApiKey, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(kavitaApiKey = v) } }

            Text("Suwayomi-server", style = MaterialTheme.typography.titleMedium)
            Field("URL", f.suwayomiUrl, "https://suwayomi.example.com") { v -> vm.edit { it.copy(suwayomiUrl = v) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("LOGIN" to "Login (simple/UI)", "BASIC_AUTH" to "Basic Auth").forEach { (mode, label) ->
                    FilterChip(f.suwayomiAuth == mode, { vm.edit { it.copy(suwayomiAuth = mode) } }, label = { Text(label) })
                }
            }
            Field("Usuario (vacío si no hay autenticación)", f.suwayomiUser, autofill = ContentType.Username) { v -> vm.edit { it.copy(suwayomiUser = v) } }
            Field("Contraseña", f.suwayomiPassword, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(suwayomiPassword = v) } }

            val autofill = LocalAutofillManager.current
            Button(onClick = {
                // Avisa al servicio de autorrelleno de que el formulario se ha enviado: Bitwarden ofrece guardar.
                autofill?.commit()
                vm.saveAndTest()
            }, modifier = Modifier.fillMaxWidth()) { Text("Guardar y probar conexión") }

            Text("MyAnimeList", style = MaterialTheme.typography.titleMedium)
            when {
                !state.malConfigured -> Text("Añade mal.clientId=… a local.properties y recompila para activar MAL.")
                state.malLoggedIn -> OutlinedButton(onClick = { vm.malLogout() }) { Text("Cerrar sesión de MAL") }
                else -> Button(onClick = {
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(vm.malAuthUrl()))
                }) { Text("Conectar con MyAnimeList") }
            }

            Text("Descargas", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Descargar solo con Wi-Fi")
                    Text("Si lo desactivas, también con datos móviles", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.downloadOnlyWifi, onCheckedChange = vm::setDownloadOnlyWifi)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Borrar lo ya leído")
                    Text("Libera espacio al terminar; se conserva lo último leído de cada serie", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.deleteAfterRead, onCheckedChange = vm::setDeleteAfterRead)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Espacio usado: ${state.downloadsBytes?.let(::formatBytes) ?: "…"}", Modifier.weight(1f))
                OutlinedButton(onClick = vm::deleteAllDownloads, enabled = (state.downloadsBytes ?: 0) > 0) { Text("Borrar todo") }
            }

            Text("Capítulos nuevos", style = MaterialTheme.typography.titleMedium)
            val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            Text("Buscar en segundo plano", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Nunca", 6 to "Cada 6 h", 12 to "Cada 12 h", 24 to "Cada día", 168 to "Cada semana").forEach { (hours, label) ->
                    FilterChip(state.updates.intervalHours == hours, {
                        vm.setUpdates { it.copy(intervalHours = hours) }
                        if (hours > 0 && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }, label = { Text(label) })
                }
            }
            if (state.updates.intervalHours > 0) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Solo con Wi-Fi", Modifier.weight(1f))
                    Switch(checked = state.updates.onlyWifi, onCheckedChange = { v -> vm.setUpdates { it.copy(onlyWifi = v) } })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Saltar series terminadas")
                        Text("Finalizadas en el servidor o marcadas como completadas o abandonadas", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = state.updates.skipCompleted, onCheckedChange = { v -> vm.setUpdates { it.copy(skipCompleted = v) } })
                }
            }

            Text("Carpeta del móvil", style = MaterialTheme.typography.titleMedium)
            Text(
                "Los EPUB y CBZ que pongas en ella se añaden solos. Una subcarpeta por serie agrupa sus capítulos; los CBZ con ComicInfo.xml usan sus datos.",
                style = MaterialTheme.typography.bodySmall,
            )
            val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::setFolder) }
            state.folder?.let { Text("Vigilando: $it", style = MaterialTheme.typography.bodyMedium) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickFolder.launch(null) }, enabled = !state.busy) { Text(if (state.folder == null) "Elegir carpeta" else "Cambiar") }
                if (state.folder != null) {
                    OutlinedButton(onClick = vm::scanFolder, enabled = !state.busy) { Text("Buscar ahora") }
                    OutlinedButton(onClick = { vm.setFolder(null) }, enabled = !state.busy) { Text("Quitar") }
                }
            }

            Text("Copia de seguridad", style = MaterialTheme.typography.titleMedium)
            Text(
                "Biblioteca, progreso, estados, categorías, citas, vínculos con MAL, estadísticas y ajustes de lectura. No incluye claves ni contraseñas ni descargas.",
                style = MaterialTheme.typography.bodySmall,
            )
            val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(vm::exportBackup) }
            val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restoreBackup) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportBackup.launch(Backup.fileName()) }, enabled = !state.busy) { Text("Crear copia") }
                OutlinedButton(onClick = { restoreBackup.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text("Restaurar") }
            }

            Text("Bloqueo", style = MaterialTheme.typography.titleMedium)
            val activity = context as FragmentActivity
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pedir huella o PIN al abrir")
                    Text("Usa el desbloqueo del móvil (huella, cara o PIN)", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = state.security.lock, onCheckedChange = { on ->
                    when {
                        !on -> authenticate(activity, "Quitar el bloqueo") { e -> if (e == null) vm.setSecurity { it.copy(lock = false) } }
                        !canLock(activity) -> Toast.makeText(context, "Configura una huella o un PIN en el móvil primero", Toast.LENGTH_LONG).show()
                        else -> authenticate(activity, "Activar el bloqueo") { e ->
                            if (e == null) { AppLock.unlocked(); vm.setSecurity { it.copy(lock = true) } }
                        }
                    }
                })
            }
            if (state.security.lock) {
                Text("Volver a pedirlo tras", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Siempre", 60 to "1 min", 300 to "5 min", 1800 to "30 min").forEach { (seconds, label) ->
                        FilterChip(state.security.lockAfterSeconds == seconds, { vm.setSecurity { it.copy(lockAfterSeconds = seconds) } }, label = { Text(label) })
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ocultar en apps recientes y bloquear capturas", Modifier.weight(1f))
                    Switch(checked = state.security.hideInRecents, onCheckedChange = { v -> vm.setSecurity { it.copy(hideInRecents = v) } })
                }
            }

            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    placeholder: String? = null,
    secret: Boolean = false,
    autofill: ContentType? = null,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth().then(
            if (autofill != null) Modifier.semantics { contentType = autofill } else Modifier,
        ),
    )
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}
