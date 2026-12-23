package dev.hondana.app.ui.reader

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.AnimSpeed
import dev.hondana.app.data.DoublePage
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.PageScale
import dev.hondana.app.data.ReaderBackground
import dev.hondana.app.data.ReaderOrientation
import dev.hondana.app.data.SeriesReaderProfile
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapInvert
import dev.hondana.app.data.TapLayout
import dev.hondana.app.data.TapZones
import dev.hondana.app.data.TintMode
import dev.hondana.app.data.VerticalNavPosition
import dev.hondana.app.data.WidePages
import dev.hondana.app.data.ZoomStart
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.core.model.ReadingMode

/** Panel de ajustes del lector de manga organizado en 3 pestañas (estilo Mihon). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingsSheet(
    mode: ReadingMode,
    settings: MangaSettings,
    profile: SeriesReaderProfile,
    onMode: (ReadingMode) -> Unit,
    onProfile: ((SeriesReaderProfile) -> SeriesReaderProfile) -> Unit,
    onChange: ((MangaSettings) -> MangaSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf(stringResource(R.string.modo), stringResource(R.string.general), stringResource(R.string.color))

    HondanaSheet(onDismiss, lowered = true) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                tabs.forEachIndexed { i, title ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, maxLines = 1) })
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> ReadingModeTab(mode, settings, profile, onMode, onProfile, onChange)
                    1 -> GeneralTab(mode, settings, onChange)
                    2 -> FilterTab(settings, onChange)
                }
            }
        }
    }
}

@Composable
private fun ReadingModeTab(
    mode: ReadingMode,
    settings: MangaSettings,
    profile: SeriesReaderProfile,
    onMode: (ReadingMode) -> Unit,
    onProfile: ((SeriesReaderProfile) -> SeriesReaderProfile) -> Unit,
    onChange: ((MangaSettings) -> MangaSettings) -> Unit,
) {
    Section(stringResource(R.string.modo_de_lectura_esta_serie))
    Chips(ReadingMode.entries, mode, { it.label() }, onMode)

    Section(stringResource(R.string.orientacion_esta_serie_global))
    Chips(ReaderOrientation.entries, settings.orientation, { it.label() }) { v ->
        onProfile { it.copy(orientation = v) }
    }

    if (mode.paged) {
        Section(stringResource(R.string.ajuste_de_pagina))
        Chips(PageScale.entries, settings.scale, { it.label() }) { v ->
            onChange { it.copy(scale = v) }
            onProfile { it.copy(scale = v) }
        }
        if (settings.scale != PageScale.FIT_SCREEN && settings.doublePage != DoublePage.OFF) {
            Text(stringResource(R.string.en_doble_pagina_se_ven_enteras), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (settings.scale == PageScale.FIT_HEIGHT) {
            Section(stringResource(R.string.por_donde_empieza_la_pagina))
            Chips(ZoomStart.entries, settings.zoomStart, { it.label() }) { v -> onChange { it.copy(zoomStart = v) } }
        }
        Section(stringResource(R.string.doble_pagina))
        Chips(DoublePage.entries, settings.doublePage, { it.label() }) { v ->
            onChange { it.copy(doublePage = v) }
            onProfile { it.copy(doublePage = v) }
        }
        if (settings.doublePage != DoublePage.OFF) {
            Toggle(stringResource(R.string.portada_sola), stringResource(R.string.la_primera_pagina_de_cada_capitulo), settings.coverAlone) { v ->
                onChange { it.copy(coverAlone = v) }
            }
        }
        Section(stringResource(R.string.paginas_apaisadas_en_una_pagina))
        Chips(WidePages.entries, settings.widePages, { it.label() }) { v -> onChange { it.copy(widePages = v) } }
        Toggle(stringResource(R.string.desplazar_con_zoom_al_tocar), stringResource(R.string.recorre_la_pagina_antes_de_pasar), settings.navigatePan) { v ->
            onChange { it.copy(navigatePan = v) }
        }
    } else {
        Section(stringResource(R.string.webtoon_vertical))
        Text(stringResource(R.string.margen_lateral, settings.webtoonSidePadding), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = settings.webtoonSidePadding.toFloat(),
            onValueChange = { v -> onChange { it.copy(webtoonSidePadding = v.toInt()) } },
            valueRange = 0f..25f,
            steps = 4,
        )
        Section(stringResource(R.string.navegador_vertical_rapido))
        Chips(VerticalNavPosition.entries, settings.verticalNavigator, { it.label() }) { v ->
            onChange { it.copy(verticalNavigator = v) }
        }
    }

    Toggle(stringResource(R.string.recortar_bordes), stringResource(R.string.quita_los_margenes_blancos_o_negros), settings.cropBorders) { v ->
        onChange { it.copy(cropBorders = v) }
        onProfile { it.copy(cropBorders = v) }
    }
    if (profile != SeriesReaderProfile()) {
        FilterChip(
            selected = false,
            onClick = { onProfile { SeriesReaderProfile() } },
            label = { Text(stringResource(R.string.usar_ajustes_globales_para_esta_serie)) },
        )
    }
}

@Composable
private fun GeneralTab(
    mode: ReadingMode,
    settings: MangaSettings,
    onChange: ((MangaSettings) -> MangaSettings) -> Unit,
) {
    Section(stringResource(R.string.fondo_del_lector))
    Chips(ReaderBackground.entries, settings.background, { it.label() }) { v -> onChange { it.copy(background = v) } }

    Toggle(stringResource(R.string.mostrar_numero_de_pagina), stringResource(R.string.visible_discretamente_aunque_las_barras_esten), settings.showPageNumber) { v ->
        onChange { it.copy(showPageNumber = v) }
    }
    Toggle(stringResource(R.string.aprovechar_zona_de_camara_notch), null, settings.cutoutShort) { v -> onChange { it.copy(cutoutShort = v) } }
    Toggle(stringResource(R.string.saltar_capitulos_ya_leidos), null, settings.skipReadChapters) { v -> onChange { it.copy(skipReadChapters = v) } }
    Toggle(stringResource(R.string.invertir_botones_de_volumen), stringResource(R.string.subir_volumen_avanza_bajar_retrocede), settings.invertVolumeKeys) { v ->
        onChange { it.copy(invertVolumeKeys = v) }
    }

    if (mode.paged) { // hacia abajo no hay zoom
        Section(stringResource(R.string.velocidad_del_zoom_por_doble_toque))
        Chips(AnimSpeed.entries, settings.doubleTapAnimSpeed, { it.label() }) { v -> onChange { it.copy(doubleTapAnimSpeed = v) } }
    }

    Section(stringResource(R.string.zonas_de_toque))
    Chips(TapLayout.entries, settings.tapLayout, { it.label() }) { v -> onChange { it.copy(tapLayout = v) } }
    if (settings.tapLayout != TapLayout.OFF) {
        Chips(TapInvert.entries, settings.tapInvert, { it.label() }) { v -> onChange { it.copy(tapInvert = v) } }
        TapPreview(TapZones.preview(settings.tapLayout, settings.tapInvert, rtl = mode.nextOnLeft, vertical = !mode.paged))
    }

    Section(stringResource(R.string.pantallas_e_ink))
    Toggle(stringResource(R.string.modo_e_ink), stringResource(R.string.sin_animaciones_y_con_fondo_blanco), settings.eink) { v -> onChange { it.copy(eink = v) } }
    Toggle(stringResource(R.string.destello_al_pasar_pagina), stringResource(R.string.limpia_el_fantasma_de_la_pagina), settings.flash) { v -> onChange { it.copy(flash = v) } }
    if (settings.flash) {
        Chips(listOf(false, true), settings.flashWhite, { if (it) "Blanco" else "Negro" }) { v -> onChange { it.copy(flashWhite = v) } }
        Chips(listOf(1, 2, 3, 5), settings.flashEvery, { if (it == 1) "Cada página" else "Cada $it" }) { v -> onChange { it.copy(flashEvery = v) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterTab(
    settings: MangaSettings,
    onChange: ((MangaSettings) -> MangaSettings) -> Unit,
) {
    Section(stringResource(R.string.imagen))
    Toggle(stringResource(R.string.escala_de_grises), null, settings.grayscale) { v -> onChange { it.copy(grayscale = v) } }
    Toggle(stringResource(R.string.invertir_colores), stringResource(R.string.paginas_en_negativo_para_leer_a), settings.invert) { v -> onChange { it.copy(invert = v) } }
    Text(stringResource(R.string.atenuar, (settings.dim / MangaSettings.MAX_DIM * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
    Slider(
        value = settings.dim,
        onValueChange = { v -> onChange { it.withDim(v) } },
        valueRange = 0f..MangaSettings.MAX_DIM,
    )

    Section(stringResource(R.string.filtro_de_color))
    Text(
        if (settings.tintAlpha <= 0f) stringResource(R.string.apagado) else stringResource(R.string.intensidad, (settings.tintAlpha * 100).toInt()),
        style = MaterialTheme.typography.bodyMedium,
    )
    Slider(value = settings.tintAlpha, onValueChange = { v -> onChange { it.copy(tintAlpha = v) } }, valueRange = 0f..0.8f)
    if (settings.tintAlpha > 0f) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TINTS.forEach { (color, name) ->
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .border(if (settings.tintColor == color) 3.dp else 1.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .clickable { onChange { it.copy(tintColor = color) } }
                        .semantics { contentDescription = name },
                )
            }
        }
        Chips(TintMode.entries, settings.tintMode, { it.label() }) { v -> onChange { it.copy(tintMode = v) } }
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
                                TapAction.PREV -> stringResource(R.string.anterior)
                                TapAction.NEXT -> stringResource(R.string.siguiente)
                                TapAction.MENU -> stringResource(R.string.menu)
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
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

internal fun ReadingMode.label() = when (this) {
    // Se dice hacia dónde va el dedo: «de derecha a izquierda» puede ser la lectura o el gesto, que van al revés.
    ReadingMode.PAGED_RTL -> "Manga: deslizar a la derecha"
    ReadingMode.PAGED_RTL_LEFT -> "Manga: deslizar a la izquierda"
    ReadingMode.PAGED_LTR -> "Cómic: deslizar a la izquierda"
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

private fun ReaderBackground.label() = when (this) {
    ReaderBackground.BLACK -> "Negro"
    ReaderBackground.GRAY -> "Gris"
    ReaderBackground.WHITE -> "Blanco"
    ReaderBackground.AUTO -> "Automático"
}

private fun VerticalNavPosition.label() = when (this) {
    VerticalNavPosition.OFF -> "No"
    VerticalNavPosition.RIGHT -> "Derecha"
    VerticalNavPosition.LEFT -> "Izquierda"
}

private fun AnimSpeed.label() = when (this) {
    AnimSpeed.NONE -> "Sin anim."
    AnimSpeed.FAST -> "Rápida"
    AnimSpeed.NORMAL -> "Normal"
}

private fun ZoomStart.label() = when (this) {
    ZoomStart.AUTO -> "Por donde se lee"
    ZoomStart.LEFT -> "Izquierda"
    ZoomStart.RIGHT -> "Derecha"
    ZoomStart.CENTER -> "Centro"
}
