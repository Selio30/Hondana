package dev.hondana.app.ui

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.MaterialTheme

/** Pestaña "Más": incógnito, cola de descargas, citas, estadísticas y ajustes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    onDownloads: () -> Unit,
    onQuotes: () -> Unit,
    onStats: () -> Unit,
    onSettings: () -> Unit,
    /** Versión nueva que se puede instalar; null = ninguna. */
    update: String?,
    onUpdate: () -> Unit,
    settings: SettingsRepository = koinInject(),
) {
    val appPrefs by settings.app.collectAsStateWithLifecycle(initialValue = AppPrefs())
    val scope = rememberCoroutineScope()
    fun toggleIncognito(value: Boolean) = scope.launch { settings.saveApp(appPrefs.copy(incognito = value)) }

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.mas)) }) }) { padding ->
        Column(Modifier.padding(padding)) {
            if (update != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.hondana_x_disponible, update)) },
                    supportingContent = { Text(stringResource(R.string.toca_para_ver_que_trae)) },
                    leadingContent = { Icon(Icons.Default.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clickable(onClick = onUpdate),
                )
                HorizontalDivider()
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.modo_incognito)) },
                supportingContent = { Text(stringResource(R.string.pausa_el_historial_las_estadisticas_y)) },
                leadingContent = { Icon(Icons.Default.VisibilityOff, null) },
                trailingContent = { Switch(checked = appPrefs.incognito, onCheckedChange = ::toggleIncognito) },
                modifier = Modifier.clickable { toggleIncognito(!appPrefs.incognito) },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.descargas)) },
                supportingContent = { Text(stringResource(R.string.cola_de_descargas_activas_pausar_o)) },
                leadingContent = { Icon(Icons.Default.Download, null) },
                modifier = Modifier.clickable(onClick = onDownloads),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.citas_y_marcadores)) },
                supportingContent = { Text(stringResource(R.string.lo_subrayado_en_todas_las_novelas)) },
                leadingContent = { Icon(Icons.Default.FormatQuote, null) },
                modifier = Modifier.clickable(onClick = onQuotes),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.estadisticas)) },
                supportingContent = { Text(stringResource(R.string.tiempo_de_lectura_rachas_y_series)) },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.ShowChart, null) },
                modifier = Modifier.clickable(onClick = onStats),
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.ajustes)) },
                supportingContent = { Text(stringResource(R.string.apariencia_biblioteca_lector_servidores_mal_descargas)) },
                leadingContent = { Icon(Icons.Default.Settings, null) },
                modifier = Modifier.clickable(onClick = onSettings),
            )
        }
    }
}
