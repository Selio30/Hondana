package dev.hondana.app.ui.series

import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import dev.hondana.core.database.cover
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.LocalLibrary
import androidx.compose.material.icons.outlined.Delete
import dev.hondana.app.data.TrackProgress
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.model.PublicationStatus
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesScreen(
    seriesId: Long,
    onBack: () -> Unit,
    onRead: (chapterId: Long) -> Unit,
    vm: SeriesViewModel = koinViewModel { parametersOf(seriesId) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val track by vm.track.collectAsStateWithLifecycle()
    val series = state.series
    var searchingTrack by remember { mutableStateOf(false) }
    var organizing by remember { mutableStateOf(false) }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedCategories by vm.seriesCategories.collectAsStateWithLifecycle()

    if (organizing && series != null) {
        OrganizeSheet(
            status = series.readingStatus,
            categories = categories,
            selected = selectedCategories,
            onStatus = vm::setReadingStatus,
            onToggle = { id, member -> vm.setCategory(id, member) },
            onCreate = vm::createCategory,
            onDelete = vm::deleteCategory,
            onDismiss = { organizing = false },
        )
    }

    if (searchingTrack) {
        TrackSearchSheet(
            ui = track,
            onSearch = vm::searchTrack,
            onSelect = { searchingTrack = false; vm.link(it) },
            onDismiss = { searchingTrack = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(series?.title.orEmpty(), maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                actions = {
                    if (series != null) {
                        IconButton(onClick = { vm.setFavorite(!series.favorite) }) {
                            Icon(
                                if (series.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                if (series.favorite) "Quitar de favoritos" else "Añadir a favoritos",
                            )
                        }
                    }
                    IconButton(onClick = vm::toggleOrder) { Icon(Icons.Default.SwapVert, "Invertir orden") }
                    var downloadMenu by remember { mutableStateOf(false) }
                    if (series?.sourceId == LocalLibrary.SOURCE_ID) {
                        // Archivo del móvil: ya está descargado; solo se puede quitar de la biblioteca.
                        Box {
                            IconButton(onClick = { downloadMenu = true }) { Icon(Icons.Outlined.Delete, "Quitar de la biblioteca") }
                            DropdownMenu(expanded = downloadMenu, onDismissRequest = { downloadMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Quitar de la biblioteca y borrar la copia") },
                                    onClick = { downloadMenu = false; vm.removeLocal(onBack) },
                                )
                            }
                        }
                    } else {
                        Box {
                            IconButton(onClick = { downloadMenu = true }) { Icon(Icons.Outlined.Download, "Descargas") }
                            DropdownMenu(expanded = downloadMenu, onDismissRequest = { downloadMenu = false }) {
                                DropdownMenuItem(text = { Text("Descargar no leídos") }, onClick = { downloadMenu = false; vm.downloadUnread() })
                                DropdownMenuItem(text = { Text("Descargar todo") }, onClick = { downloadMenu = false; vm.downloadAll() })
                                DropdownMenuItem(text = { Text("Borrar descargas de esta serie") }, onClick = { downloadMenu = false; vm.deleteAllDownloads() })
                            }
                        }
                    }
                    Box {
                        var more by remember { mutableStateOf(false) }
                        IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "Más opciones") }
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            DropdownMenuItem(text = { Text("Estado y categorías") }, onClick = { more = false; organizing = true })
                            if (series?.customCover != null) {
                                DropdownMenuItem(text = { Text("Restablecer portada") }, onClick = { more = false; vm.resetCover() })
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            state.next?.let { next ->
                val started = state.chapters.any { it.isRead || it.lastPageRead > 0 }
                ExtendedFloatingActionButton(
                    onClick = { onRead(next.id) },
                    icon = { Icon(Icons.Default.PlayArrow, null) },
                    text = { Text(if (started) "Continuar · ${next.title}" else "Empezar", maxLines = 1) },
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.refresh() },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Row(Modifier.padding(16.dp)) {
                        AsyncImage(
                            series?.cover,
                            null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(110.dp).height(165.dp).clip(RoundedCornerShape(8.dp)),
                        )
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(series?.authors.orEmpty(), style = MaterialTheme.typography.labelLarge)
                            Text(series?.status?.label().orEmpty(), style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(series?.genres.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 3)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${state.readCount}/${state.chapters.size} leídos",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            state.malId?.let { Text("MAL #$it", style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    var expanded by remember { mutableStateOf(false) }
                    series?.summary?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            it,
                            Modifier.padding(horizontal = 16.dp).combinedClickableCompat { expanded = !expanded },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (expanded) Int.MAX_VALUE else 4,
                        )
                    }
                    state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
                    TrackSection(
                        link = state.track,
                        ui = track,
                        onLink = { vm.openTrackSearch(); searchingTrack = true },
                        vm = vm,
                    )
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                }
                items(state.shown, key = { it.id }) { ch ->
                    ChapterRow(
                        chapter = ch,
                        download = state.downloads[ch.id],
                        onOpen = { onRead(ch.id) },
                        onToggleRead = { vm.toggleRead(ch) },
                        onMarkPrevious = { vm.markPreviousRead(ch) },
                        onDownload = { vm.download(ch) },
                        onCancelDownload = { vm.cancelDownload(ch) },
                        onDeleteDownload = { vm.deleteDownload(ch) },
                    )
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    chapter: ChapterEntity,
    download: DownloadState?,
    onOpen: () -> Unit,
    onToggleRead: () -> Unit,
    onMarkPrevious: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text(chapter.title, maxLines = 2) },
            supportingContent = {
                val vol = when {
                    TrackProgress.isRealVolume(chapter.volume) -> "Vol. ${chapter.volume!!.toInt()} · "
                    chapter.volume != null -> "Extra · "
                    else -> ""
                }
                val progress = when {
                    chapter.isRead -> "Leído"
                    chapter.lastPageRead > 0 -> "Página ${chapter.lastPageRead}" + (chapter.pageCount?.let { "/$it" } ?: "")
                    else -> ""
                }
                Text("$vol$progress")
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chapter.sourceId != LocalLibrary.SOURCE_ID) {
                        DownloadButton(chapter.downloadedPath != null, download, onDownload, onCancelDownload, onDeleteDownload)
                    }
                    IconButton(onClick = onToggleRead) {
                        Icon(
                            if (chapter.isRead) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            if (chapter.isRead) "Marcar como no leído" else "Marcar como leído",
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .alpha(if (chapter.isRead) 0.5f else 1f),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Marcar anteriores como leídos") }, onClick = { menu = false; onMarkPrevious() })
            DropdownMenuItem(
                text = { Text(if (chapter.isRead) "Marcar como no leído" else "Marcar como leído") },
                onClick = { menu = false; onToggleRead() },
            )
            if (chapter.sourceId == LocalLibrary.SOURCE_ID) {
                // Archivo del móvil: no hay descarga que gestionar.
            } else if (chapter.downloadedPath != null) {
                DropdownMenuItem(text = { Text("Borrar descarga") }, onClick = { menu = false; onDeleteDownload() })
            } else if (download == null || download == DownloadState.Failed) {
                DropdownMenuItem(text = { Text("Descargar") }, onClick = { menu = false; onDownload() })
            }
        }
    }
}

/** Icono de descarga del capítulo: descargar, progreso (toca para cancelar), descargado o error. */
@Composable
private fun DownloadButton(
    downloaded: Boolean,
    state: DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Box {
        when {
            downloaded -> IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.DownloadDone, "Descargado", tint = MaterialTheme.colorScheme.primary)
            }
            state is DownloadState.Running -> IconButton(onClick = onCancel) {
                CircularProgressIndicator(progress = { state.progress }, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            }
            state == DownloadState.Queued -> IconButton(onClick = onCancel) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            }
            state == DownloadState.Failed -> IconButton(onClick = onDownload) {
                Icon(Icons.Outlined.ErrorOutline, "Error al descargar. Reintentar", tint = MaterialTheme.colorScheme.error)
            }
            else -> IconButton(onClick = onDownload) { Icon(Icons.Outlined.Download, "Descargar") }
        }
        DropdownMenu(expanded = confirmDelete, onDismissRequest = { confirmDelete = false }) {
            DropdownMenuItem(text = { Text("Borrar descarga") }, onClick = { confirmDelete = false; onDelete() })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.then(Modifier.combinedClickable(onClick = onClick))

private fun PublicationStatus.label() = when (this) {
    PublicationStatus.ONGOING -> "En publicación"
    PublicationStatus.COMPLETED -> "Finalizada"
    PublicationStatus.HIATUS -> "En pausa"
    PublicationStatus.CANCELLED -> "Cancelada"
    PublicationStatus.UNKNOWN -> ""
}
