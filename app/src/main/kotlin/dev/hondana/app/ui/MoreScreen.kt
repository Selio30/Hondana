package dev.hondana.app.ui

import androidx.compose.material.icons.filled.KeyOff
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.SettingsRepository
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import dev.hondana.app.ui.components.ActionRow
import dev.hondana.app.ui.components.BadgeTone
import dev.hondana.app.ui.components.IconBadge
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.SwitchRow
import androidx.compose.runtime.getValue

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
    /** La clave de GitHub ha dejado de valer: no se enteraría de las versiones nuevas. */
    badKey: Boolean,
    onUpdate: () -> Unit,
    settings: SettingsRepository = koinInject(),
) {
    val appPrefs by settings.app.collectAsStateWithLifecycle(initialValue = AppPrefs())
    val scope = rememberCoroutineScope()
    fun toggleIncognito(value: Boolean) = scope.launch { settings.saveApp(appPrefs.copy(incognito = value)) }

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.mas)) }) }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (badKey) {
                OptionGroup {
                    row {
                        ActionRow(stringResource(R.string.la_clave_de_github_no_vale), stringResource(R.string.la_clave_de_github_no_vale_detalle), icon = { IconBadge(Icons.Default.KeyOff, BadgeTone.NEUTRAL) }, onClick = onUpdate)
                    }
                }
            }
            if (update != null) {
                OptionGroup {
                    row {
                        ActionRow(stringResource(R.string.hondana_x_disponible, update), stringResource(R.string.toca_para_ver_que_trae), icon = { IconBadge(Icons.Default.SystemUpdate, BadgeTone.PRIMARY) }, onClick = onUpdate)
                    }
                }
            }
            OptionGroup {
                row { ActionRow(stringResource(R.string.descargas), stringResource(R.string.cola_de_descargas_activas_pausar_o), icon = { IconBadge(Icons.Default.Download, BadgeTone.SECONDARY) }, onClick = onDownloads) }
                row { ActionRow(stringResource(R.string.citas_y_marcadores), stringResource(R.string.lo_subrayado_en_todas_las_novelas), icon = { IconBadge(Icons.Default.FormatQuote, BadgeTone.SECONDARY) }, onClick = onQuotes) }
                row { ActionRow(stringResource(R.string.estadisticas), stringResource(R.string.tiempo_de_lectura_rachas_y_series), icon = { IconBadge(Icons.AutoMirrored.Filled.ShowChart, BadgeTone.SECONDARY) }, onClick = onStats) }
            }
            OptionGroup {
                row { SwitchRow(stringResource(R.string.modo_incognito), stringResource(R.string.pausa_el_historial_las_estadisticas_y), Icons.Default.VisibilityOff, appPrefs.incognito, BadgeTone.SECONDARY) { toggleIncognito(it) } }
                row { ActionRow(stringResource(R.string.ajustes), stringResource(R.string.apariencia_biblioteca_lector_servidores_mal_descargas), icon = { IconBadge(Icons.Default.Settings, BadgeTone.SECONDARY) }, onClick = onSettings) }
            }
        }
    }
}
