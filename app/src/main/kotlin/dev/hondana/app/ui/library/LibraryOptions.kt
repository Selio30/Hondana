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
import dev.hondana.app.data.Genres
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.NoAdultContent
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.SliderRow
import dev.hondana.app.ui.components.SwitchRow
import kotlin.math.roundToInt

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
    var tab by rememberSaveable { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        PrimaryTabRow(tab, containerColor = Color.Transparent) {
            listOf(R.string.filtros, R.string.orden, R.string.vista).forEachIndexed { i, label ->
                Tab(tab == i, { tab = i }, text = { Text(stringResource(label), maxLines = 1) })
            }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (tab) {
                0 -> FilterOptions(prefs, sources, onChange)
                1 -> SortOptions(prefs, onChange)
                else -> ViewOptions(prefs, explore, onExplore = { onExplore(it); onDismiss() }, onChange)
            }
        }
    }
}

@Composable
private fun FilterOptions(prefs: LibraryPrefs, sources: List<Pair<String, String>>, onChange: ((LibraryPrefs) -> LibraryPrefs) -> Unit) {
    OptionGroup(stringResource(R.string.ocultar)) {
        row { SwitchRow(stringResource(R.string.completadas), stringResource(R.string.completadas_detalle), Icons.Default.DoneAll, prefs.hideCompleted) { v -> onChange { it.copy(hideCompleted = v) } } }
        row { SwitchRow(stringResource(R.string.mas_18), stringResource(R.string.mas_18_detalle), Icons.Default.NoAdultContent, prefs.hideAdult) { v -> onChange { it.copy(hideAdult = v) } } }
    }
    OptionGroup(stringResource(R.string.ver_solo)) {
        row { SwitchRow(stringResource(R.string.sin_leer), icon = Icons.Default.MarkEmailUnread, checked = prefs.onlyUnread) { v -> onChange { it.copy(onlyUnread = v) } } }
        row { SwitchRow(stringResource(R.string.con_descargas), icon = Icons.Default.DownloadDone, checked = prefs.onlyDownloaded) { v -> onChange { it.copy(onlyDownloaded = v) } } }
        row { SwitchRow(stringResource(R.string.favoritas), icon = Icons.Default.Favorite, checked = prefs.onlyFavorites) { v -> onChange { it.copy(onlyFavorites = v) } } }
    }
    Chips(stringResource(R.string.estado), listOf(null to stringResource(R.string.todos)) + ReadingStatus.entries.map { it to it.label() }, prefs.status) { v -> onChange { it.copy(status = v) } }
    if (sources.size > 1) {
        Chips(stringResource(R.string.fuente_servidor), listOf(null to stringResource(R.string.todas)) + sources, prefs.sourceId) { v -> onChange { it.copy(sourceId = v) } }
    }
    val tracked = listOf(
        TriFilter.ALL to stringResource(R.string.todas),
        TriFilter.ONLY to stringResource(R.string.vinculadas),
        TriFilter.EXCLUDE to stringResource(R.string.sin_vincular),
    )
    Chips(stringResource(R.string.seguimiento), tracked, prefs.tracked) { v -> onChange { it.copy(tracked = v) } }
}

@Composable
private fun SortOptions(prefs: LibraryPrefs, onChange: ((LibraryPrefs) -> LibraryPrefs) -> Unit) {
    Chips(stringResource(R.string.ordenar_por), LibrarySort.entries.map { it to it.label() }, prefs.sort) { v -> onChange { it.copy(sort = v) } }
    OptionGroup {
        row { SwitchRow(stringResource(R.string.orden_inverso), icon = Icons.Default.SwapVert, checked = prefs.descending) { v -> onChange { it.copy(descending = v) } } }
    }
}

@Composable
private fun ViewOptions(prefs: LibraryPrefs, explore: LibraryExplore, onExplore: (LibraryExplore) -> Unit, onChange: ((LibraryPrefs) -> LibraryPrefs) -> Unit) {
    Chips(stringResource(R.string.explorar_por), LibraryExplore.entries.map { it to it.label() }, explore, onExplore)
    Chips(stringResource(R.string.vista), LibraryDisplay.entries.map { it to it.label() }, prefs.display) { v -> onChange { it.copy(display = v) } }
    val auto = stringResource(R.string.automatico)
    OptionGroup {
        if (prefs.display != LibraryDisplay.LIST) {
            row {
                SliderRow(stringResource(R.string.columnas), if (prefs.columnsPortrait == 0) auto else "${prefs.columnsPortrait}", Icons.Default.StayCurrentPortrait, prefs.columnsPortrait.toFloat(), 0f..6f, 5) { v ->
                    onChange { it.copy(columnsPortrait = v.roundToInt()) }
                }
            }
            row {
                SliderRow(stringResource(R.string.columnas_apaisado), if (prefs.columnsLandscape == 0) auto else "${prefs.columnsLandscape}", Icons.Default.StayCurrentLandscape, prefs.columnsLandscape.toFloat(), 0f..8f, 7) { v ->
                    onChange { it.copy(columnsLandscape = v.roundToInt()) }
                }
            }
        }
        row { SwitchRow(stringResource(R.string.widget_continue_title), icon = Icons.Default.PlayCircle, checked = prefs.showContinue) { v -> onChange { it.copy(showContinue = v) } } }
        row { SwitchRow(stringResource(R.string.categorias_en_pestanas), icon = Icons.Default.Tab, checked = prefs.categoryTabs) { v -> onChange { it.copy(categoryTabs = v) } } }
        if (prefs.categoryTabs) {
            row { SwitchRow(stringResource(R.string.mostrar_contador_en_las_pestanas), icon = Icons.Default.Numbers, checked = prefs.showTabCount) { v -> onChange { it.copy(showTabCount = v) } } }
        }
    }
    OptionGroup(stringResource(R.string.distintivos)) {
        row { SwitchRow(stringResource(R.string.sin_leer), icon = Icons.Default.MarkEmailUnread, checked = prefs.badgeUnread) { v -> onChange { it.copy(badgeUnread = v) } } }
        row { SwitchRow(stringResource(R.string.descargados), icon = Icons.Default.DownloadDone, checked = prefs.badgeDownloaded) { v -> onChange { it.copy(badgeDownloaded = v) } } }
        row { SwitchRow(stringResource(R.string.servidor_k_s_l), icon = Icons.Default.Dns, checked = prefs.badgeSource) { v -> onChange { it.copy(badgeSource = v) } } }
        row { SwitchRow(stringResource(R.string.archivos_del_movil), icon = Icons.Default.PhoneAndroid, checked = prefs.badgeLocal) { v -> onChange { it.copy(badgeLocal = v) } } }
    }
}

/** Elegir uno entre varios, todos a la vista. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) = Column {
    Text(title, Modifier.padding(start = 16.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    FlowRow(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> FilterChip(value == selected, { onSelect(value) }, label = { Text(label) }) }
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
    LibraryExplore.COLLECTIONS -> Genres.of(item.series.genres).ifEmpty { listOf("Sin género") }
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
