package dev.hondana.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.SettingsRepository
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Pestaña "Más": incógnito, cola de descargas, citas, estadísticas y ajustes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    onDownloads: () -> Unit,
    onQuotes: () -> Unit,
    onStats: () -> Unit,
    onSettings: () -> Unit,
    settings: SettingsRepository = koinInject(),
) {
    val appPrefs by settings.app.collectAsStateWithLifecycle(initialValue = AppPrefs())
    val scope = rememberCoroutineScope()
    fun toggleIncognito(value: Boolean) = scope.launch { settings.saveApp(appPrefs.copy(incognito = value)) }

    Scaffold(topBar = { TopAppBar(title = { Text("Más") }) }) { padding ->
        Column(Modifier.padding(padding)) {
            ListItem(
                headlineContent = { Text("Modo incógnito") },
                supportingContent = { Text("Pausa el historial, las estadísticas y la sincronización de progreso") },
                leadingContent = { Icon(Icons.Default.VisibilityOff, null) },
                trailingContent = { Switch(checked = appPrefs.incognito, onCheckedChange = ::toggleIncognito) },
                modifier = Modifier.clickable { toggleIncognito(!appPrefs.incognito) },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Descargas") },
                supportingContent = { Text("Cola de descargas activas, pausar o cancelar") },
                leadingContent = { Icon(Icons.Default.Download, null) },
                modifier = Modifier.clickable(onClick = onDownloads),
            )
            ListItem(
                headlineContent = { Text("Citas y marcadores") },
                supportingContent = { Text("Lo subrayado en todas las novelas; se puede exportar") },
                leadingContent = { Icon(Icons.Default.FormatQuote, null) },
                modifier = Modifier.clickable(onClick = onQuotes),
            )
            ListItem(
                headlineContent = { Text("Estadísticas") },
                supportingContent = { Text("Tiempo de lectura, rachas y series más leídas") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.ShowChart, null) },
                modifier = Modifier.clickable(onClick = onStats),
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Ajustes") },
                supportingContent = { Text("Apariencia, biblioteca, lector, servidores, MAL, descargas y copias") },
                leadingContent = { Icon(Icons.Default.Settings, null) },
                modifier = Modifier.clickable(onClick = onSettings),
            )
        }
    }
}
