package dev.hondana.app.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.DoublePage
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.core.model.ReadingMode

/** Panel de ajustes del lector de manga. El modo es de la serie; el resto, de todo el lector. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingsSheet(
    mode: ReadingMode,
    settings: MangaSettings,
    onMode: (ReadingMode) -> Unit,
    onChange: ((MangaSettings) -> MangaSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Modo de lectura (esta serie)")
            Chips(ReadingMode.entries, mode, { it.label() }, onMode)

            val paged = mode == ReadingMode.PAGED_RTL || mode == ReadingMode.PAGED_LTR
            if (paged) {
                Section("Ajuste de página")
                Chips(PageScale.entries, settings.scale, { it.label() }) { v -> onChange { it.copy(scale = v) } }
                Section("Doble página")
                Chips(DoublePage.entries, settings.doublePage, { it.label() }) { v -> onChange { it.copy(doublePage = v) } }
                if (settings.doublePage != DoublePage.OFF) {
                    Toggle("Portada sola", "La primera página de cada capítulo no se empareja", settings.coverAlone) { v ->
                        onChange { it.copy(coverAlone = v) }
                    }
                }
            }

            Section("Imagen")
            Toggle("Recortar bordes", "Quita los márgenes blancos o negros", settings.cropBorders) { v -> onChange { it.copy(cropBorders = v) } }
            Toggle("Escala de grises", null, settings.grayscale) { v -> onChange { it.copy(grayscale = v) } }
            Toggle("Invertir colores", "Páginas en negativo para leer a oscuras", settings.invert) { v -> onChange { it.copy(invert = v) } }
            Text("Atenuar: ${(settings.dim / MangaSettings.MAX_DIM * 100).toInt()} %", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = settings.dim,
                onValueChange = { v -> onChange { it.withDim(v) } },
                valueRange = 0f..MangaSettings.MAX_DIM,
            )
            Toggle("Modo e-ink", "Sin animaciones y con fondo blanco", settings.eink) { v -> onChange { it.copy(eink = v) } }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(values: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { v -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label(v)) }) }
    }
}

@Composable
private fun Toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

internal fun ReadingMode.label() = when (this) {
    ReadingMode.PAGED_RTL -> "Manga (RTL)"
    ReadingMode.PAGED_LTR -> "Cómic (LTR)"
    ReadingMode.VERTICAL -> "Vertical"
    ReadingMode.WEBTOON -> "Webtoon"
}

private fun PageScale.label() = when (this) {
    PageScale.FIT_SCREEN -> "Pantalla"
    PageScale.FIT_WIDTH -> "Ancho"
    PageScale.FIT_HEIGHT -> "Alto"
}

private fun DoublePage.label() = when (this) {
    DoublePage.OFF -> "No"
    DoublePage.LANDSCAPE -> "En horizontal"
    DoublePage.ALWAYS -> "Siempre"
}
