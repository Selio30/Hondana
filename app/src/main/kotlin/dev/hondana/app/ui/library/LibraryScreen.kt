package dev.hondana.app.ui.library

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
            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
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
                if (state.continueReading.isNotEmpty() && state.query.isBlank()) {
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
                items(state.series, key = { it.series.id }) { item ->
                    val unread = if (item.chapterCount > 0) item.unreadCount else item.series.remoteUnread ?: 0
                    Cover(item.series.title, item.series.cover, badge = unread.takeIf { it > 0 }) {
                        onOpenSeries(item.series.id)
                    }
                }
            }
        }
    }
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
