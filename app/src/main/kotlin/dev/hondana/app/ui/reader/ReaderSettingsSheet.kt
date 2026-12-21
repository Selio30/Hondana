package dev.hondana.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapInvert
import dev.hondana.app.data.TapLayout
import dev.hondana.app.data.TapZones
import dev.hondana.app.data.TintMode
import dev.hondana.app.data.WidePages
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
                Section("Páginas apaisadas (en una página)")
                Chips(WidePages.entries, settings.widePages, { it.label() }) { v -> onChange { it.copy(widePages = v) } }
            }

            Section("Zonas de toque")
            Chips(TapLayout.entries, settings.tapLayout, { it.label() }) { v -> onChange { it.copy(tapLayout = v) } }
            if (settings.tapLayout != TapLayout.OFF) {
                Chips(TapInvert.entries, settings.tapInvert, { it.label() }) { v -> onChange { it.copy(tapInvert = v) } }
                TapPreview(
                    TapZones.preview(
                        settings.tapLayout, settings.tapInvert,
                        rtl = mode == ReadingMode.PAGED_RTL,
                        vertical = mode == ReadingMode.VERTICAL || mode == ReadingMode.WEBTOON,
                    ),
                )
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

            Section("Filtro de color")
            Text(
                if (settings.tintAlpha <= 0f) "Apagado" else "Intensidad: ${(settings.tintAlpha * 100).toInt()} %",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(value = settings.tintAlpha, onValueChange = { v -> onChange { it.copy(tintAlpha = v) } }, valueRange = 0f..0.8f)
            if (settings.tintAlpha > 0f) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TINTS.forEach { (color, name) ->
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color(color))
                                .border(if (settings.tintColor == color) 3.dp else 1.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { onChange { it.copy(tintColor = color) } }
                                .semantics { contentDescription = name },
                        )
                    }
                }
                Chips(TintMode.entries, settings.tintMode, { it.label() }) { v -> onChange { it.copy(tintMode = v) } }
            }

            Section("Pantallas e-ink")
            Toggle("Modo e-ink", "Sin animaciones y con fondo blanco", settings.eink) { v -> onChange { it.copy(eink = v) } }
            Toggle("Destello al pasar página", "Limpia el fantasma de la página anterior", settings.flash) { v -> onChange { it.copy(flash = v) } }
            if (settings.flash) {
                Chips(listOf(false, true), settings.flashWhite, { if (it) "Blanco" else "Negro" }) { v -> onChange { it.copy(flashWhite = v) } }
                Chips(listOf(1, 2, 3, 5), settings.flashEvery, { if (it == 1) "Cada página" else "Cada $it" }) { v -> onChange { it.copy(flashEvery = v) } }
            }
        }
    }
}

/** Vista previa 3×3 de las zonas de toque. */
@Composable
private fun TapPreview(grid: List<List<TapAction>>) {
    Column(
        Modifier.fillMaxWidth(0.55f).aspectRatio(0.75f).clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
    ) {
        grid.forEach { row ->
            Row(Modifier.weight(1f)) {
                row.forEach { action ->
                    Box(
                        Modifier.weight(1f).fillMaxHeight().background(
                            when (action) {
                                TapAction.PREV -> Color(0x8042A5F5)
                                TapAction.NEXT -> Color(0x8066BB6A)
                                TapAction.MENU -> Color.Transparent
                            },
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            when (action) {
                                TapAction.PREV -> "Anterior"
                                TapAction.NEXT -> "Siguiente"
                                TapAction.MENU -> "Menú"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}

private val TINTS = listOf(
    0xFFFF9800 to "Cálido",
    0xFFC8A165 to "Sepia",
    0xFFE53935 to "Rojo nocturno",
    0xFF42A5F5 to "Azul",
    0xFF66BB6A to "Verde",
)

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

private fun WidePages.label() = when (this) {
    WidePages.KEEP -> "Enteras"
    WidePages.SPLIT -> "Partir en dos"
    WidePages.ROTATE -> "Girar"
}

private fun TapLayout.label() = when (this) {
    TapLayout.AUTO -> "Automático"
    TapLayout.L -> "En L"
    TapLayout.KINDLE -> "Kindle"
    TapLayout.EDGE -> "Bordes"
    TapLayout.SIDES -> "Lados"
    TapLayout.OFF -> "Desactivadas"
}

private fun TapInvert.label() = when (this) {
    TapInvert.NONE -> "Sin invertir"
    TapInvert.HORIZONTAL -> "Invertir horizontal"
    TapInvert.VERTICAL -> "Invertir vertical"
    TapInvert.BOTH -> "Invertir ambas"
}

private fun TintMode.label() = when (this) {
    TintMode.NORMAL -> "Normal"
    TintMode.MULTIPLY -> "Multiplicar"
    TintMode.SCREEN -> "Trama"
    TintMode.OVERLAY -> "Superponer"
    TintMode.LIGHTEN -> "Aclarar"
    TintMode.DARKEN -> "Oscurecer"
}
