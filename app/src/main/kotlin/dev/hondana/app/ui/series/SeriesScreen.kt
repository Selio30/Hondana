package dev.hondana.app.ui.series

import dev.hondana.core.model.runCatchingCancellable
import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.data.TrackProgress
import dev.hondana.app.ui.library.LibraryViewModel
import dev.hondana.app.ui.theme.CoverColor
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.cover
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.PublicationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SeriesScreen(
    seriesId: Long,
    onBack: () -> Unit,
    onRead: (chapterId: Long, autoSpeak: Boolean) -> Unit,
    onGenreClick: (String) -> Unit = {},
    vm: SeriesViewModel = koinViewModel { parametersOf(seriesId) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val track by vm.track.collectAsStateWithLifecycle()
    val series = state.series
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedCategories by vm.seriesCategories.collectAsStateWithLifecycle()

    var searchingTrack by remember { mutableStateOf(false) }
    var organizing by remember { mutableStateOf(false) }
    var filteringChapters by remember { mutableStateOf(false) }
    var searchingChapters by remember { mutableStateOf(false) }
    var editingNotes by remember { mutableStateOf(false) }
    var editingMeta by remember { mutableStateOf(false) }
    var selectedChapterIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val selecting = selectedChapterIds.isNotEmpty()

    BackHandler(enabled = selecting || searchingChapters) {
        if (selecting) selectedChapterIds = emptySet()
        else { searchingChapters = false; vm.setChapterQuery("") }
    }

    // Color dinámico extraído de la portada (estilo Material You / Mihon)
    val baseScheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    var coverAccent by remember(series?.cover) { mutableStateOf<Color?>(null) }
    LaunchedEffect(series?.cover, state.appPrefs.dynamicCoverColor) {
        val url = series?.cover
        if (!state.appPrefs.dynamicCoverColor || url.isNullOrBlank()) {
            coverAccent = null
            return@LaunchedEffect
        }
        coverAccent = withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val req = ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
                val img = ImageLoader(context).execute(req).image ?: return@runCatchingCancellable null
                CoverColor.extract(img.toBitmap())
            }.getOrNull()
        }
    }
    val screenScheme = remember(baseScheme, coverAccent) {
        coverAccent?.let { CoverColor.accentScheme(baseScheme, it) } ?: baseScheme
    }

    MaterialTheme(colorScheme = screenScheme) {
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
        if (filteringChapters) {
            ChapterSettingsSheet(
                prefs = state.chapterPrefs,
                onChange = vm::updateChapterPrefs,
                onSetDefault = vm::setChapterPrefsAsDefault,
                onReset = vm::resetChapterPrefs,
                onDismiss = { filteringChapters = false },
            )
        }
        if (editingNotes && series != null) {
            SeriesNotesDialog(
                initialNotes = series.notes.orEmpty(),
                onSave = vm::setNotes,
                onDismiss = { editingNotes = false },
            )
        }
        if (editingMeta && series != null) {
            EditMetadataDialog(
                series = series,
                onSave = vm::updateMetadata,
                onDismiss = { editingMeta = false },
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
                if (selecting) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        navigationIcon = {
                            IconButton(onClick = { selectedChapterIds = emptySet() }) { Icon(Icons.Default.Close, "Cancelar selección") }
                        },
                        title = { Text("${selectedChapterIds.size}") },
                        actions = {
                            IconButton(onClick = { selectedChapterIds = state.shown.map { it.id }.toSet() }) {
                                Icon(Icons.Default.SelectAll, "Seleccionar todo")
                            }
                            IconButton(onClick = {
                                val shownIds = state.shown.map { it.id }.toSet()
                                selectedChapterIds = shownIds - selectedChapterIds
                            }) { Icon(Icons.Default.FlipToBack, "Invertir selección") }
                            IconButton(onClick = {
                                val idxs = state.shown.mapIndexedNotNull { i, c -> if (c.id in selectedChapterIds) i else null }
                                if (idxs.size >= 2) {
                                    selectedChapterIds = state.shown.subList(idxs.first(), idxs.last() + 1).map { it.id }.toSet()
                                }
                            }) { Icon(Icons.Default.UnfoldMore, "Seleccionar rango") }
                        },
                    )
                } else {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                        title = {
                            if (searchingChapters) {
                                OutlinedTextField(
                                    value = state.chapterQuery,
                                    onValueChange = vm::setChapterQuery,
                                    placeholder = { Text("Buscar capítulo") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                Text(series?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
                        actions = {
                            IconButton(onClick = {
                                searchingChapters = !searchingChapters
                                if (!searchingChapters) vm.setChapterQuery("")
                            }) { Icon(Icons.Default.Search, "Buscar capítulos") }
                            IconButton(onClick = { filteringChapters = true }) {
                                BadgedBox(badge = { if (state.chapterPrefs.hasFilters) Badge() }) {
                                    Icon(Icons.Default.FilterList, "Filtrar y ordenar capítulos")
                                }
                            }
                            var downloadMenu by remember { mutableStateOf(false) }
                            if (series?.sourceId == LocalLibrary.SOURCE_ID) {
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
                                    DropdownMenuItem(text = { Text("Notas de la serie") }, onClick = { more = false; editingNotes = true })
                                    if (series?.sourceId == LocalLibrary.SOURCE_ID) {
                                        DropdownMenuItem(text = { Text("Editar metadatos") }, onClick = { more = false; editingMeta = true })
                                    }
                                    DropdownMenuItem(text = { Text("Invertir orden") }, onClick = { more = false; vm.toggleOrder() })
                                    if (series?.customCover != null) {
                                        DropdownMenuItem(text = { Text("Restablecer portada") }, onClick = { more = false; vm.resetCover() })
                                    }
                                }
                            }
                        },
                    )
                }
            },
            bottomBar = {
                if (selecting) {
                    val selectedList = state.chapters.filter { it.id in selectedChapterIds }
                    Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            IconButton(onClick = { vm.setBookmarkBatch(selectedList, selectedList.any { !it.bookmarked }); selectedChapterIds = emptySet() }) {
                                Icon(Icons.Default.Bookmark, "Marcador")
                            }
                            IconButton(onClick = { vm.setReadBatch(selectedList, true); selectedChapterIds = emptySet() }) {
                                Icon(Icons.Default.DoneAll, "Marcar leídos")
                            }
                            IconButton(onClick = { vm.setReadBatch(selectedList, false); selectedChapterIds = emptySet() }) {
                                Icon(Icons.Outlined.CheckCircle, "Marcar no leídos")
                            }
                            if (series?.sourceId != LocalLibrary.SOURCE_ID) {
                                IconButton(onClick = { vm.downloadChapters(selectedList); selectedChapterIds = emptySet() }) {
                                    Icon(Icons.Outlined.Download, "Descargar")
                                }
                                IconButton(onClick = { vm.deleteDownloads(selectedList); selectedChapterIds = emptySet() }) {
                                    Icon(Icons.Outlined.Delete, "Borrar descargas")
                                }
                            }
                        }
                    }
                }
            },
            floatingActionButton = {
                if (!selecting) {
                    state.next?.let { next ->
                        val started = state.chapters.any { it.isRead || it.lastPageRead > 0 }
                        ExtendedFloatingActionButton(
                            onClick = { onRead(next.id, false) },
                            icon = { Icon(Icons.Default.PlayArrow, null) },
                            text = { Text(if (started) "Continuar" else "Empezar", maxLines = 1) },
                        )
                    }
                }
            },
        ) { padding ->
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { vm.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    // Cabecera estilo Mihon con fondo difuminado de portada
                    item {
                        Box(Modifier.fillMaxWidth()) {
                            series?.cover?.let { cover ->
                                AsyncImage(
                                    model = cover,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .blur(16.dp)
                                        .alpha(0.28f),
                                )
                            }
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.2f),
                                                MaterialTheme.colorScheme.surface,
                                            ),
                                        ),
                                    ),
                            )
                            Column(Modifier.padding(top = padding.calculateTopPadding())) {
                                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(
                                        series?.cover,
                                        null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.width(108.dp).height(162.dp).clip(RoundedCornerShape(10.dp)),
                                    )
                                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                                        Text(
                                            series?.title.orEmpty(),
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!series?.authors.isNullOrBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(series?.authors.orEmpty(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        val meta = listOfNotNull(
                                            series?.status?.label()?.takeIf { it.isNotBlank() },
                                            series?.sourceId?.let(LibraryViewModel::sourceLabel),
                                        ).joinToString(" · ")
                                        Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "${state.readCount}/${state.chapters.size} leídos",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }

                                // Fila de 4 acciones rápidas (estilo Mihon + TTS directo para EPUB)
                                if (series != null) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                    ) {
                                        ActionButton(
                                            icon = if (series.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            label = if (series.favorite) "Favorito" else "Añadir",
                                            active = series.favorite,
                                            onClick = { vm.setFavorite(!series.favorite) },
                                        )
                                        ActionButton(
                                            icon = Icons.Outlined.Category,
                                            label = if (selectedCategories.isNotEmpty()) "${selectedCategories.size} categ." else "Estado",
                                            active = selectedCategories.isNotEmpty() || series.readingStatus != null,
                                            onClick = { organizing = true },
                                        )
                                        if (series.kind == MediaKind.LIGHT_NOVEL && state.next?.format == ChapterFormat.EPUB) {
                                            ActionButton(
                                                icon = Icons.Default.Headphones,
                                                label = "Escuchar",
                                                active = false,
                                                onClick = { state.next?.let { onRead(it.id, true) } },
                                            )
                                        } else {
                                            ActionButton(
                                                icon = Icons.Outlined.Sync,
                                                label = state.track?.let { if (it.score > 0) "MAL ★${it.score}" else "MAL" } ?: "MAL",
                                                active = state.track != null,
                                                onClick = { if (track.loggedIn) { vm.openTrackSearch(); searchingTrack = true } },
                                            )
                                        }
                                        ActionButton(
                                            icon = if (series.sourceId == LocalLibrary.SOURCE_ID) Icons.Default.Edit else Icons.Outlined.EditNote,
                                            label = if (series.sourceId == LocalLibrary.SOURCE_ID) "Editar" else "Notas",
                                            active = !series.notes.isNullOrBlank(),
                                            onClick = {
                                                if (series.sourceId == LocalLibrary.SOURCE_ID) editingMeta = true
                                                else editingNotes = true
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Sinopsis con degradado y botón expandir/contraer
                        series?.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                            var expanded by remember { mutableStateOf(false) }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .animateContentSize()
                                    .clickable { expanded = !expanded },
                            ) {
                                Box {
                                    Text(
                                        summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!expanded) {
                                        Box(
                                            Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .height(28.dp)
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(Color.Transparent, MaterialTheme.colorScheme.surface),
                                                    ),
                                                ),
                                        )
                                    }
                                }
                                Icon(
                                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = if (expanded) "Contraer" else "Expandir",
                                    modifier = Modifier.align(Alignment.CenterHorizontally).size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // Chips clicables de géneros (filtran la biblioteca)
                        if (state.genres.isNotEmpty()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(bottom = 6.dp),
                            ) {
                                items(state.genres) { g ->
                                    AssistChip(onClick = { onGenreClick(g) }, label = { Text(g, style = MaterialTheme.typography.labelMedium) })
                                }
                            }
                        }

                        // Vista previa de notas si existen
                        series?.notes?.takeIf { it.isNotBlank() }?.let { note ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clickable { editingNotes = true },
                            ) {
                                Text(
                                    note,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }

                        state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.error) }
                        TrackSection(
                            link = state.track,
                            ui = track,
                            onLink = { vm.openTrackSearch(); searchingTrack = true },
                            vm = vm,
                        )

                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${state.shown.size} capítulos",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = vm::toggleOrder, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Default.SwapVert, "Invertir orden", modifier = Modifier.size(20.dp))
                            }
                        }
                        HorizontalDivider()
                    }

                    items(state.shown, key = { it.id }) { ch ->
                        val isSelected = ch.id in selectedChapterIds
                        val toggleSelect = {
                            selectedChapterIds = if (isSelected) selectedChapterIds - ch.id else selectedChapterIds + ch.id
                        }
                        ChapterRow(
                            chapter = ch,
                            display = state.chapterPrefs.display,
                            download = state.downloads[ch.id],
                            selected = isSelected,
                            swipeStart = if (selecting) SwipeAction.OFF else state.appPrefs.chapterSwipeStart,
                            swipeEnd = if (selecting) SwipeAction.OFF else state.appPrefs.chapterSwipeEnd,
                            onOpen = { if (selecting) toggleSelect() else onRead(ch.id, false) },
                            onLongClick = toggleSelect,
                            onToggleRead = { vm.toggleRead(ch) },
                            onToggleBookmark = { vm.toggleBookmark(ch) },
                            onMarkPrevious = { vm.markPreviousRead(ch) },
                            onDownload = { vm.download(ch) },
                            onCancelDownload = { vm.cancelDownload(ch) },
                            onDeleteDownload = { vm.deleteDownload(ch) },
                        )
                    }
                    item { Spacer(Modifier.height(padding.calculateBottomPadding() + 88.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .width(64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ChapterRow(
    chapter: ChapterEntity,
    display: ChapterDisplay,
    download: DownloadState?,
    selected: Boolean,
    swipeStart: SwipeAction,
    swipeEnd: SwipeAction,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleBookmark: () -> Unit,
    onMarkPrevious: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }

    fun triggerSwipe(action: SwipeAction) {
        when (action) {
            SwipeAction.BOOKMARK -> onToggleBookmark()
            SwipeAction.MARK_READ -> onToggleRead()
            SwipeAction.DOWNLOAD -> {
                if (chapter.sourceId != LocalLibrary.SOURCE_ID && chapter.downloadedPath == null) onDownload()
            }
            SwipeAction.OFF -> Unit
        }
    }

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { target ->
            when (target) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    if (swipeStart != SwipeAction.OFF) triggerSwipe(swipeStart)
                    false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    if (swipeEnd != SwipeAction.OFF) triggerSwipe(swipeEnd)
                    false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )

    val rowContent: @Composable () -> Unit = {
        Box(Modifier.background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface)) {
            ListItem(
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!chapter.isRead) {
                            Box(
                                Modifier
                                    .padding(end = 6.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        if (chapter.bookmarked) {
                            Icon(
                                Icons.Default.Bookmark,
                                contentDescription = "Marcado",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 4.dp).size(15.dp),
                            )
                        }
                        val label = if (display == ChapterDisplay.NUMBER && chapter.number > 0f) {
                            "Capítulo " + if (chapter.number % 1f == 0f) chapter.number.toInt() else chapter.number
                        } else chapter.title
                        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                },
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
                    .combinedClickable(onClick = onOpen, onClickLabel = "Leer", onLongClick = onLongClick, onLongClickLabel = "Más opciones")
                    .alpha(if (chapter.isRead) 0.5f else 1f),
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Marcar anteriores como leídos") }, onClick = { menu = false; onMarkPrevious() })
                DropdownMenuItem(
                    text = { Text(if (chapter.bookmarked) "Quitar marcador" else "Añadir marcador") },
                    onClick = { menu = false; onToggleBookmark() },
                )
                DropdownMenuItem(
                    text = { Text(if (chapter.isRead) "Marcar como no leído" else "Marcar como leído") },
                    onClick = { menu = false; onToggleRead() },
                )
                if (chapter.sourceId != LocalLibrary.SOURCE_ID) {
                    if (chapter.downloadedPath != null) {
                        DropdownMenuItem(text = { Text("Borrar descarga") }, onClick = { menu = false; onDeleteDownload() })
                    } else if (download == null || download == DownloadState.Failed) {
                        DropdownMenuItem(text = { Text("Descargar") }, onClick = { menu = false; onDownload() })
                    }
                }
            }
        }
    }

    if (swipeStart == SwipeAction.OFF && swipeEnd == SwipeAction.OFF) {
        rowContent()
    } else {
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = swipeStart != SwipeAction.OFF,
            enableDismissFromEndToStart = swipeEnd != SwipeAction.OFF,
            backgroundContent = {
                val dir = dismissState.dismissDirection
                val action = if (dir == SwipeToDismissBoxValue.StartToEnd) swipeStart else swipeEnd
                val bg = when (action) {
                    SwipeAction.BOOKMARK -> MaterialTheme.colorScheme.primaryContainer
                    SwipeAction.MARK_READ -> MaterialTheme.colorScheme.tertiaryContainer
                    SwipeAction.DOWNLOAD -> MaterialTheme.colorScheme.secondaryContainer
                    SwipeAction.OFF -> Color.Transparent
                }
                val icon = when (action) {
                    SwipeAction.BOOKMARK -> if (chapter.bookmarked) Icons.Outlined.BookmarkBorder else Icons.Default.Bookmark
                    SwipeAction.MARK_READ -> if (chapter.isRead) Icons.Outlined.CheckCircle else Icons.Filled.CheckCircle
                    SwipeAction.DOWNLOAD -> Icons.Outlined.Download
                    SwipeAction.OFF -> null
                }
                Box(
                    Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp),
                    contentAlignment = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    if (icon != null) Icon(icon, null)
                }
            },
            content = { rowContent() },
        )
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

private fun PublicationStatus.label() = when (this) {
    PublicationStatus.ONGOING -> "En publicación"
    PublicationStatus.COMPLETED -> "Finalizada"
    PublicationStatus.HIATUS -> "En pausa"
    PublicationStatus.CANCELLED -> "Cancelada"
    PublicationStatus.UNKNOWN -> ""
}
