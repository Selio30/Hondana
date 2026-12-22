package dev.hondana.app.ui.library

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.LibraryDisplay
import dev.hondana.app.data.LibraryExplore
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LibrarySort
import dev.hondana.app.data.TriFilter
import dev.hondana.app.ui.label
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import java.util.Locale

// Hoja de opciones (filtros, orden, vista) y exploración por autores, formatos y géneros.

/** Orden, filtros, vista, columnas y distintivos de la biblioteca. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun LibraryOptionsSheet(
    prefs: LibraryPrefs,
    explore: LibraryExplore,
    sources: List<Pair<String, String>>,
    onExplore: (LibraryExplore) -> Unit,
    onChange: ((LibraryPrefs) -> LibraryPrefs) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OptionTitle(stringResource(R.string.explorar_por))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryExplore.entries.forEach { m ->
                    FilterChip(explore == m, { onExplore(m); onDismiss() }, label = { Text(m.label()) })
                }
            }

            OptionTitle(stringResource(R.string.ordenar_por))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibrarySort.entries.forEach { sort ->
                    FilterChip(prefs.sort == sort, { onChange { it.copy(sort = sort) } }, label = { Text(sort.label()) })
                }
            }
            OptionSwitch(stringResource(R.string.orden_inverso), prefs.descending) { v -> onChange { it.copy(descending = v) } }

            if (sources.size > 1) {
                OptionTitle(stringResource(R.string.fuente_servidor))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(prefs.sourceId == null, { onChange { it.copy(sourceId = null) } }, label = { Text(stringResource(R.string.todas)) })
                    sources.forEach { (id, label) ->
                        FilterChip(prefs.sourceId == id, { onChange { it.copy(sourceId = id) } }, label = { Text(label) })
                    }
                }
            }

            OptionTitle(stringResource(R.string.estado))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(prefs.status == null, { onChange { it.copy(status = null) } }, label = { Text(stringResource(R.string.todos)) })
                ReadingStatus.entries.forEach { st ->
                    FilterChip(prefs.status == st, { onChange { it.copy(status = st) } }, label = { Text(st.label()) })
                }
            }

            OptionTitle(stringResource(R.string.seguimiento_mal))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TriFilter.entries.forEach { t ->
                    val label = when (t) {
                        TriFilter.ALL -> stringResource(R.string.todas)
                        TriFilter.ONLY -> stringResource(R.string.vinculadas)
                        TriFilter.EXCLUDE -> stringResource(R.string.sin_vincular)
                    }
                    FilterChip(prefs.tracked == t, { onChange { it.copy(tracked = t) } }, label = { Text(label) })
                }
            }

            OptionSwitch(stringResource(R.string.solo_con_capitulos_sin_leer), prefs.onlyUnread) { v -> onChange { it.copy(onlyUnread = v) } }
            OptionSwitch(stringResource(R.string.solo_con_descargas), prefs.onlyDownloaded) { v -> onChange { it.copy(onlyDownloaded = v) } }
            OptionSwitch(stringResource(R.string.solo_favoritos), prefs.onlyFavorites) { v -> onChange { it.copy(onlyFavorites = v) } }

            OptionTitle(stringResource(R.string.vista))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryDisplay.entries.forEach { d ->
                    FilterChip(prefs.display == d, { onChange { it.copy(display = d) } }, label = { Text(d.label()) })
                }
            }
            if (prefs.display != LibraryDisplay.LIST) {
                Text(
                    "Columnas en vertical: ${if (prefs.columnsPortrait == 0) "Auto" else prefs.columnsPortrait}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = prefs.columnsPortrait.toFloat(),
                    onValueChange = { v -> onChange { it.copy(columnsPortrait = v.toInt()) } },
                    valueRange = 0f..6f,
                    steps = 5,
                )
                Text(
                    "Columnas en horizontal: ${if (prefs.columnsLandscape == 0) "Auto" else prefs.columnsLandscape}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = prefs.columnsLandscape.toFloat(),
                    onValueChange = { v -> onChange { it.copy(columnsLandscape = v.toInt()) } },
                    valueRange = 0f..8f,
                    steps = 7,
                )
            }
            OptionSwitch(stringResource(R.string.mostrar_seguir_leyendo), prefs.showContinue) { v -> onChange { it.copy(showContinue = v) } }
            OptionSwitch(stringResource(R.string.pestanas_deslizables_de_categorias), prefs.categoryTabs) { v -> onChange { it.copy(categoryTabs = v) } }
            if (prefs.categoryTabs) {
                OptionSwitch(stringResource(R.string.mostrar_contador_en_las_pestanas), prefs.showTabCount) { v -> onChange { it.copy(showTabCount = v) } }
            }

            OptionTitle(stringResource(R.string.distintivos))
            OptionSwitch(stringResource(R.string.sin_leer), prefs.badgeUnread) { v -> onChange { it.copy(badgeUnread = v) } }
            OptionSwitch(stringResource(R.string.descargados), prefs.badgeDownloaded) { v -> onChange { it.copy(badgeDownloaded = v) } }
            OptionSwitch(stringResource(R.string.servidor_k_s_l), prefs.badgeSource) { v -> onChange { it.copy(badgeSource = v) } }
            OptionSwitch(stringResource(R.string.archivos_del_movil), prefs.badgeLocal) { v -> onChange { it.copy(badgeLocal = v) } }
        }
    }
}

@Composable
internal fun OptionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
}

@Composable
internal fun OptionSwitch(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

internal fun LibrarySort.label() = when (this) {
    LibrarySort.TITLE -> "Título"
    LibrarySort.LAST_READ -> "Última lectura"
    LibrarySort.UNREAD -> "Sin leer"
    LibrarySort.ADDED -> "Añadidas"
    LibrarySort.UPDATED -> "Novedades"
    LibrarySort.TRACKER_SCORE -> "Nota MAL"
    LibrarySort.TOTAL_CHAPTERS -> "Total capítulos"
    LibrarySort.RANDOM -> "Aleatorio"
}

internal fun LibraryDisplay.label() = when (this) {
    LibraryDisplay.COMFORTABLE -> "Cuadrícula"
    LibraryDisplay.COMPACT -> "Compacta"
    LibraryDisplay.COVER_ONLY -> "Solo portada"
    LibraryDisplay.LIST -> "Lista"
}

internal fun LibraryExplore.label() = when (this) {
    LibraryExplore.SERIES -> "Series"
    LibraryExplore.AUTHORS -> "Autores"
    LibraryExplore.FORMATS -> "Formatos"
    LibraryExplore.COLLECTIONS -> "Géneros"
}

@Composable
internal fun ExploreList(
    all: List<SeriesWithUnread>,
    mode: LibraryExplore,
    onPickGroup: (String) -> Unit,
    onBackToSeries: () -> Unit,
) {
    val groups = remember(all, mode) { exploreGroups(all, mode) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.agrupado, mode.label()), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onBackToSeries) { Text(stringResource(R.string.ver_series)) }
            }
            HorizontalDivider()
        }
        items(groups, key = { it.first }) { (name, count) ->
            ListItem(
                headlineContent = { Text(name) },
                trailingContent = { Badge { Text(count.toString()) } },
                modifier = Modifier.clickable { onPickGroup(name) },
            )
        }
    }
}

internal fun exploreKeys(item: SeriesWithUnread, mode: LibraryExplore): List<String> = when (mode) {
    LibraryExplore.SERIES -> listOf(item.series.title)
    LibraryExplore.AUTHORS -> item.series.authors.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Autor desconocido") }
    LibraryExplore.FORMATS -> listOf(if (item.series.kind == MediaKind.MANGA) "Manga / Cómic" else "Novela ligera (EPUB)")
    LibraryExplore.COLLECTIONS -> item.series.genres.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Sin género") }
}

/**
 * Forma comparable del nombre de un grupo. Los autores llegan escritos de varias maneras según el servidor
 * («Eiichirou Oda», «ODA Eiichiro»): no cuentan el orden, las mayúsculas, los signos ni las vocales largas
 * del japonés. Tampoco lo que va entre paréntesis, que suele ser el mismo nombre en japonés («KAMIYA Yuu (榎宮祐)»).
 */
internal fun exploreId(mode: LibraryExplore, name: String): String {
    val plain = name.lowercase(Locale.ROOT).trim()
    if (mode != LibraryExplore.AUTHORS) return plain
    return comparableAuthor(plain.replace(IN_PARENTHESES, " ")).ifEmpty { comparableAuthor(plain) }
}

private fun comparableAuthor(name: String): String =
    name.replace(NOT_LETTERS, " ").trim().split(' ')
        .map { it.replace("ou", "o").replace("oo", "o").replace("uu", "u") }
        .sorted()
        .joinToString(" ")

private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")
private val IN_PARENTHESES = Regex("\\([^)]*\\)|（[^）]*）")

/** Grupos con su número de series, de más a menos. Cada uno lleva el nombre tal como aparece la primera vez. */
internal fun exploreGroups(items: List<SeriesWithUnread>, mode: LibraryExplore): List<Pair<String, Int>> {
    val names = LinkedHashMap<String, String>()
    val counts = LinkedHashMap<String, Int>()
    for (item in items) {
        for (name in exploreKeys(item, mode).distinctBy { exploreId(mode, it) }) {
            val id = exploreId(mode, name)
            names.getOrPut(id) { name }
            counts[id] = (counts[id] ?: 0) + 1
        }
    }
    return counts.map { (id, count) -> names.getValue(id) to count }
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
}

internal fun filterByExploreGroup(items: List<SeriesWithUnread>, mode: LibraryExplore, group: String): List<SeriesWithUnread> {
    val id = exploreId(mode, group)
    return items.filter { item -> exploreKeys(item, mode).any { exploreId(mode, it) == id } }
}
