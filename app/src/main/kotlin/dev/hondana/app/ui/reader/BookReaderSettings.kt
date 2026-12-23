@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.BookFont
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.BookTextAlign
import dev.hondana.app.data.BookTheme
import dev.hondana.app.data.DictionaryProvider
import org.readium.r2.shared.ExperimentalReadiumApi

// Panel de ajustes del lector de novela (tipografía, temas, diccionario).

/** Panel flotante compacto con vista previa en vivo (estilo ReadEra). */
@Composable
internal fun FloatingSettingsPanel(
    settings: BookSettings,
    onImportFont: () -> Unit,
    onChange: ((BookSettings) -> BookSettings) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        shadowElevation = 12.dp,
        color = MaterialTheme.colorScheme.surfaceContainer, // opaco: a poco que se transparente, el texto del libro estorba
        modifier = modifier.fillMaxWidth(0.76f).heightIn(max = 520.dp),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ajustes_del_libro), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.Close, stringResource(R.string.cerrar), Modifier.size(18.dp)) }
            }
            BookSettingsContent(
                settings = settings,
                onImportFont = onImportFont,
                onChange = onChange,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
internal fun BookSettingsContent(
    settings: BookSettings,
    onImportFont: () -> Unit,
    onChange: ((BookSettings) -> BookSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth()) {
        PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            listOf(stringResource(R.string.texto), stringResource(R.string.diseno), stringResource(R.string.tema)).forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, maxLines = 1) })
            }
        }
        Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                0 -> {
                    Label(stringResource(R.string.tamano, (settings.fontSize * 100).toInt()))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { onChange { it.withFontSize(it.fontSize - BookSettings.FONT_STEP) } }) { Text(stringResource(R.string.a)) }
                        Slider(
                            value = settings.fontSize.toFloat(),
                            onValueChange = { v -> onChange { it.withFontSize(v.toDouble()) } },
                            valueRange = BookSettings.MIN_FONT.toFloat()..BookSettings.MAX_FONT.toFloat(),
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        )
                        OutlinedButton(onClick = { onChange { it.withFontSize(it.fontSize + BookSettings.FONT_STEP) } }) { Text(stringResource(R.string.a_2)) }
                    }
                    Label("Grosor de fuente: ${"%.1f".format(settings.fontWeight)}")
                    Slider(
                        value = settings.fontWeight.toFloat(),
                        onValueChange = { v -> onChange { it.withFontWeight(v.toDouble()) } },
                        valueRange = 0.5f..2.0f,
                    )
                    Label(stringResource(R.string.fuente))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookFont.entries.filter { it != BookFont.CUSTOM || settings.customFontPath != null }.forEach { f ->
                            FilterChip(
                                selected = settings.font == f,
                                onClick = { onChange { it.copy(font = f) } },
                                label = { Text(if (f == BookFont.CUSTOM) settings.customFontName ?: stringResource(R.string.propia) else f.label(), maxLines = 1) },
                            )
                        }
                        OutlinedButton(onClick = onImportFont) { Text(stringResource(R.string.ttf_otf)) }
                    }
                }
                1 -> {
                    Label(stringResource(R.string.alineacion))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(BookTextAlign.ORIGINAL, BookTextAlign.START, BookTextAlign.JUSTIFY).forEach { a ->
                            FilterChip(selected = settings.textAlign == a || a == BookTextAlign.START && settings.textAlign == BookTextAlign.CENTER, onClick = { onChange { it.copy(textAlign = a) } }, label = { Text(a.label()) })
                        }
                    }
                    SwitchRow(stringResource(R.string.guiones_automaticos), settings.hyphens) { v -> onChange { it.copy(hyphens = v) } }
                    Label("Interlineado: ${"%.1f".format(settings.lineHeight)}")
                    Slider(settings.lineHeight.toFloat(), { v -> onChange { it.withLineHeight(v.toDouble()) } }, valueRange = 1.0f..2.2f)
                    Label("Márgenes: ${"%.1f".format(settings.margins)}")
                    Slider(settings.margins.toFloat(), { v -> onChange { it.withMargins(v.toDouble()) } }, valueRange = 0f..3f)
                    Label("Sangría de párrafo: ${bookOr(settings.paragraphIndent)}")
                    Slider(settings.paragraphIndent.toFloat(), { v -> onChange { it.withParagraphIndent(v.toDouble()) } }, valueRange = 0f..2f)
                    Label("Espacio entre párrafos: ${bookOr(settings.paragraphSpacing, "el")}")
                    Slider(settings.paragraphSpacing.toFloat(), { v -> onChange { it.withParagraphSpacing(v.toDouble()) } }, valueRange = 0f..2f)
                    HorizontalDivider()
                    SwitchRow(stringResource(R.string.dos_columnas_en_horizontal), settings.twoColumnsLandscape) { v -> onChange { it.copy(twoColumnsLandscape = v) } }
                    SwitchRow(stringResource(R.string.desplazamiento_vertical_continuo), settings.scroll) { v -> onChange { it.copy(scroll = v) } }
                    SwitchRow(stringResource(R.string.animacion_al_pasar_pagina), settings.pageTurnAnimation) { v -> onChange { it.copy(pageTurnAnimation = v) } }
                }
                2 -> {
                    Label(stringResource(R.string.tema_de_color))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BookTheme.entries.forEach { t ->
                            FilterChip(selected = settings.theme == t, onClick = { onChange { it.copy(theme = t) } }, label = { Text(t.label()) })
                        }
                    }
                    Label(stringResource(R.string.cambio_rapido_esquina_sup_der))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.dia), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
                        listOf(BookTheme.LIGHT, BookTheme.SEPIA, BookTheme.SEPIA_CONTRAST).forEach { t ->
                            FilterChip(settings.dayTheme == t, { onChange { it.copy(dayTheme = t) } }, label = { Text(t.label(), maxLines = 1) })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.noche), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
                        listOf(BookTheme.DARK, BookTheme.TWILIGHT, BookTheme.BLACK).forEach { t ->
                            FilterChip(settings.nightTheme == t, { onChange { it.copy(nightTheme = t) } }, label = { Text(t.label(), maxLines = 1) })
                        }
                    }
                    HorizontalDivider()
                    Label(stringResource(R.string.diccionario_por_defecto))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DictionaryProvider.entries.forEach { p ->
                            FilterChip(settings.dictionaryProvider == p, { onChange { it.copy(dictionaryProvider = p) } }, label = { Text(p.label()) })
                        }
                    }
                    HorizontalDivider()
                    SwitchRow(stringResource(R.string.pie_de_pagina_progreso_reloj_bateria), settings.showFooter) { v -> onChange { it.copy(showFooter = v) } }
                    SwitchRow(stringResource(R.string.respetar_colores_del_libro), settings.keepBookColors) { v -> onChange { it.copy(keepBookColors = v) } }
                    SwitchRow(stringResource(R.string.marcador_tocando_esquina_sup_izq), settings.cornerBookmarkTap) { v -> onChange { it.copy(cornerBookmarkTap = v) } }
                    SwitchRow(stringResource(R.string.panel_flotante_vista_previa_en_vivo), settings.floatingSettings) { v -> onChange { it.copy(floatingSettings = v) } }
                }
            }
        }
    }
}

/** Con 0 se respeta lo que traiga el libro. */
private fun bookOr(value: Double, article: String = "la") = if (value > 0) "%.1f".format(value) else "$article del libro"

@Composable
internal fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
}

@Composable
internal fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

internal fun BookTheme.label() = when (this) {
    BookTheme.LIGHT -> "Día"
    BookTheme.SEPIA -> "Sepia"
    BookTheme.SEPIA_CONTRAST -> "Sepia+"
    BookTheme.DARK -> "Noche"
    BookTheme.DARK_CONTRAST -> "Noche+"
    BookTheme.TWILIGHT -> "Crepúsculo"
    BookTheme.CONSOLE -> "Consola"
    BookTheme.BLACK -> "AMOLED"
}

internal fun BookFont.label() = when (this) {
    BookFont.ORIGINAL -> "Del libro"
    BookFont.MERRIWEATHER -> "Merriweather"
    BookFont.NOTO_SERIF -> "Noto Serif"
    BookFont.ALICE -> "Alice"
    BookFont.COMFORTAA -> "Comfortaa"
    BookFont.ROBOTO -> "Roboto"
    BookFont.OPEN_DYSLEXIC -> "OpenDyslexic"
    BookFont.SERIF -> "Serif"
    BookFont.SANS -> "Sans"
    BookFont.CUSTOM -> "Propia"
}

internal fun BookTextAlign.label() = when (this) {
    BookTextAlign.ORIGINAL -> "Original"
    BookTextAlign.START -> "Izquierda"
    BookTextAlign.JUSTIFY -> "Justificado"
    BookTextAlign.CENTER -> "Centrado"
}

internal fun DictionaryProvider.label() = when (this) {
    DictionaryProvider.AUTO -> "Auto"
    DictionaryProvider.RAE -> "RAE"
    DictionaryProvider.WIKTIONARY -> "Wiktionary"
    DictionaryProvider.GOOGLE_TRANSLATE -> "Google"
    DictionaryProvider.DEEPL -> "DeepL"
    DictionaryProvider.WEB -> "Web"
}

internal fun BookTheme.palette(): Palette = when (this) {
    BookTheme.LIGHT -> Palette(Color(0xFFFFFFFF), Color(0xFF141414))
    BookTheme.SEPIA -> Palette(Color(0xFFFAF4E8), Color(0xFF2B2318))
    BookTheme.SEPIA_CONTRAST -> Palette(Color(0xFFF3E6C8), Color(0xFF120C06))
    BookTheme.DARK -> Palette(Color(0xFF1C1B1F), Color(0xFFE6E1E5))
    BookTheme.DARK_CONTRAST -> Palette(Color(0xFF121212), Color(0xFFFFFFFF))
    BookTheme.TWILIGHT -> Palette(Color(0xFF1B2432), Color(0xFFD5DCE6))
    BookTheme.CONSOLE -> Palette(Color(0xFF0A140D), Color(0xFF9EE8A6))
    BookTheme.BLACK -> Palette(Color(0xFF000000), Color(0xFFBDBDBD))
}
