package dev.hondana.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import dev.hondana.app.data.LibraryDisplay
import dev.hondana.app.data.LibraryFilter
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LibrarySort
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.ui.label
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.ReadingStatus
import dev.hondana.core.database.cover
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenSeries: (Long) -> Unit,
    onContinue: (seriesId: Long, chapterId: Long) -> Unit,
    onOpenSettings: () -> Unit,
    vm: LibraryViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            Toast.makeText(context, "Importando…", Toast.LENGTH_SHORT).show()
            val (message, seriesId) = vm.import(uris)
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            seriesId?.let(onOpenSeries)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = vm::setQuery,
                            placeholder = { Text("Buscar en la biblioteca") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text("Biblioteca")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searching = !searching
                        if (!searching) vm.setQuery("")
                    }) { Icon(Icons.Default.Search, "Buscar") }
                    IconButton(onClick = { showOptions = true }) {
                        BadgedBox(badge = { if (state.prefs.hasFilters) Badge() }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, "Ordenar, filtrar y vista")
                        }
                    }
                    IconButton(onClick = { openFiles.launch(LOCAL_FILE_TYPES) }) {
                        Icon(Icons.Outlined.FileOpen, "Abrir archivo del móvil (EPUB o CBZ)")
                    }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Ajustes") }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.refresh() },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            if (state.noSources) {
                Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                    Text("Configura Kavita o Suwayomi en Ajustes, o abre un EPUB o CBZ del móvil con el botón de archivo.")
                }
                return@PullToRefreshBox
            }
            val prefs = state.prefs
            LazyVerticalGrid(
                columns = when (prefs.display) {
                    LibraryDisplay.COMFORTABLE -> GridCells.Adaptive(110.dp)
                    LibraryDisplay.COMPACT -> GridCells.Adaptive(96.dp)
                    LibraryDisplay.LIST -> GridCells.Fixed(1)
                },
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                state.errors.forEach { error ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (state.categories.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { FilterChip(state.category == null, { vm.setCategory(null) }, label = { Text("Todas") }) }
                            items(state.categories, key = { it.id }) { c ->
                                FilterChip(state.category == c.id, { vm.setCategory(c.id) }, label = { Text(c.name) })
                            }
                        }
                    }
                }
                if (prefs.showContinue && state.continueReading.isNotEmpty() && state.query.isBlank() && state.category == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Text("Seguir leyendo", style = MaterialTheme.typography.titleMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                                items(state.continueReading, key = { it.id }) { series ->
                                    Cover(
                                        title = series.title,
                                        coverUrl = series.cover,
                                        badge = null,
                                        modifier = Modifier.width(96.dp),
                                    ) {
                                        scope.launch {
                                            val chapter = vm.chapterToContinue(series.id)
                                            if (chapter != null) onContinue(series.id, chapter.id) else onOpenSeries(series.id)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(state.filter == null, { vm.setFilter(null) }, label = { Text("Todo") })
                        FilterChip(state.filter == MediaKind.MANGA, { vm.setFilter(MediaKind.MANGA) }, label = { Text("Manga") })
                        FilterChip(
                            state.filter == MediaKind.LIGHT_NOVEL,
                            { vm.setFilter(MediaKind.LIGHT_NOVEL) },
                            label = { Text("Novela ligera") },
                        )
                    }
                }
                if (state.series.isEmpty() && !state.refreshing) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            if (state.query.isNotBlank() || prefs.hasFilters || state.category != null) "Nada coincide con la búsqueda o los filtros."
                            else "La biblioteca está vacía.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
                items(state.series, key = { it.series.id }) { item ->
                    SeriesTile(item, prefs) { onOpenSeries(item.series.id) }
                }
            }
        }
    }

    if (showOptions) LibraryOptionsSheet(state.prefs, vm::updatePrefs) { showOptions = false }
}

/** Una serie de la biblioteca según la vista elegida, con sus distintivos. */
@Composable
private fun SeriesTile(item: SeriesWithUnread, prefs: LibraryPrefs, onClick: () -> Unit) {
    val s = item.series
    val unread = LibraryFilter.unread(item)
    val badges: @Composable RowScope.() -> Unit = {
        if (prefs.badgeUnread && unread > 0) Badge { Text(unread.toString()) }
        if (prefs.badgeDownloaded && item.downloadedCount > 0 && s.sourceId != LocalLibrary.SOURCE_ID) {
            Badge(containerColor = MaterialTheme.colorScheme.tertiary) { Icon(Icons.Default.DownloadDone, "Descargados", Modifier.size(10.dp)); Text(" ${item.downloadedCount}") }
        }
        if (prefs.badgeLocal && s.sourceId == LocalLibrary.SOURCE_ID) Badge(containerColor = MaterialTheme.colorScheme.secondary) { Text("Local") }
        if (s.favorite) Badge(containerColor = Color(0xFFE91E63)) { Icon(Icons.Default.Favorite, "Favorito", Modifier.size(10.dp)) }
    }
    when (prefs.display) {
        LibraryDisplay.LIST -> Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = s.cover, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.width(48.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(
                    if (s.kind == MediaKind.MANGA) "Manga" else "Novela ligera",
                    s.readingStatus?.label(),
                    "${item.chapterCount} capítulos".takeIf { item.chapterCount > 0 },
                ).joinToString(" · ")
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), content = badges)
        }
        LibraryDisplay.COMPACT -> Box(Modifier.clickable(onClick = onClick)) {
            AsyncImage(
                model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), content = badges)
            Text(
                s.title,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                    .padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 6.dp),
            )
        }
        LibraryDisplay.COMFORTABLE -> Column(Modifier.clickable(onClick = onClick)) {
            Box {
                AsyncImage(
                    model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
                )
                Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), content = badges)
            }
            Text(s.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Orden, filtros, vista y distintivos de la biblioteca. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryOptionsSheet(prefs: LibraryPrefs, onChange: ((LibraryPrefs) -> LibraryPrefs) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OptionTitle("Ordenar por")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibrarySort.entries.forEach { sort ->
                    FilterChip(prefs.sort == sort, { onChange { it.copy(sort = sort) } }, label = { Text(sort.label()) })
                }
            }
            OptionSwitch("Orden inverso", prefs.descending) { v -> onChange { it.copy(descending = v) } }

            OptionTitle("Estado")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(prefs.status == null, { onChange { it.copy(status = null) } }, label = { Text("Todos") })
                ReadingStatus.entries.forEach { st ->
                    FilterChip(prefs.status == st, { onChange { it.copy(status = st) } }, label = { Text(st.label()) })
                }
            }
            OptionSwitch("Solo con capítulos sin leer", prefs.onlyUnread) { v -> onChange { it.copy(onlyUnread = v) } }
            OptionSwitch("Solo con descargas", prefs.onlyDownloaded) { v -> onChange { it.copy(onlyDownloaded = v) } }
            OptionSwitch("Solo favoritos", prefs.onlyFavorites) { v -> onChange { it.copy(onlyFavorites = v) } }

            OptionTitle("Vista")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryDisplay.entries.forEach { d ->
                    FilterChip(prefs.display == d, { onChange { it.copy(display = d) } }, label = { Text(d.label()) })
                }
            }
            OptionSwitch("Mostrar «Seguir leyendo»", prefs.showContinue) { v -> onChange { it.copy(showContinue = v) } }

            OptionTitle("Distintivos")
            OptionSwitch("Sin leer", prefs.badgeUnread) { v -> onChange { it.copy(badgeUnread = v) } }
            OptionSwitch("Descargados", prefs.badgeDownloaded) { v -> onChange { it.copy(badgeDownloaded = v) } }
            OptionSwitch("Archivos del móvil", prefs.badgeLocal) { v -> onChange { it.copy(badgeLocal = v) } }
        }
    }
}

@Composable
private fun OptionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun OptionSwitch(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun LibrarySort.label() = when (this) {
    LibrarySort.TITLE -> "Título"
    LibrarySort.LAST_READ -> "Última lectura"
    LibrarySort.UNREAD -> "Sin leer"
    LibrarySort.ADDED -> "Añadidas"
    LibrarySort.UPDATED -> "Novedades"
}

private fun LibraryDisplay.label() = when (this) {
    LibraryDisplay.COMFORTABLE -> "Cuadrícula"
    LibraryDisplay.COMPACT -> "Compacta"
    LibraryDisplay.LIST -> "Lista"
}

@Composable
private fun Cover(title: String, coverUrl: String?, badge: Int?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box {
            AsyncImage(
                model = coverUrl,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            if (badge != null) {
                Badge(Modifier.align(Alignment.TopEnd).padding(4.dp)) { Text(badge.toString()) }
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Tipos que ofrece el selector de archivos. Muchos gestores dan los CBZ como octet-stream. */
private val LOCAL_FILE_TYPES = arrayOf(
    "application/epub+zip",
    "application/zip",
    "application/x-cbz",
    "application/vnd.comicbook+zip",
    "application/octet-stream",
)
