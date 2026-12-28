package dev.hondana.app.ui.library

import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.LibraryDisplay
import dev.hondana.app.data.LibraryFilter
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.TriFilter
import dev.hondana.app.data.sourceLabel
import dev.hondana.app.ui.label
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.database.cover
import dev.hondana.core.model.MediaKind
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import dev.hondana.app.ui.FastScroller
import dev.hondana.app.ui.position
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.DownloadDone
import dev.hondana.app.ui.components.COVER_SHAPE
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import dev.hondana.app.ui.components.TappedCover
import dev.hondana.app.ui.components.sharedCover
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import dev.hondana.app.ui.components.rememberSharedCover

// Rejilla y lista de la biblioteca, portadas y distintivos.

@Composable
internal fun LibraryGrid(
    items: List<SeriesWithUnread>,
    state: LibraryUi,
    catId: Long?,
    selectedIds: Set<Long>,
    selecting: Boolean,
    showCategoryChips: Boolean,
    /** Es la página de categoría que se está viendo, no la de al lado. */
    visible: Boolean = true,
    onOpenSeries: (Long) -> Unit,
    onLongClickSeries: (Long) -> Unit,
    onContinue: (Long) -> Unit,
    onForget: (Long) -> Unit,
    onCategory: (Long?) -> Unit,
    onFilterKind: (MediaKind?) -> Unit,
    onFilterSource: (String?) -> Unit,
    onPrefs: ((LibraryPrefs) -> LibraryPrefs) -> Unit,
    onToggleFav: (SeriesWithUnread) -> Unit,
    onOrganize: (SeriesWithUnread) -> Unit,
) {
    val prefs = state.prefs
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val customCols = if (landscape) prefs.columnsLandscape else prefs.columnsPortrait
    val columns = when {
        prefs.display == LibraryDisplay.LIST -> GridCells.Fixed(1)
        customCols > 0 -> GridCells.Fixed(customCols)
        prefs.display == LibraryDisplay.COMPACT || prefs.display == LibraryDisplay.COVER_ONLY -> GridCells.Adaptive(98.dp)
        else -> GridCells.Adaptive(112.dp)
    }

    val narrowing = prefs.narrowing()
    val grid = rememberLazyGridState()
    val progress = remember(state.allSeries) { state.allSeries.associateBy { it.series.id } }
    LazyVerticalGrid(
        columns = columns,
        state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (prefs.display == LibraryDisplay.COMFORTABLE) 16.dp else 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        state.errors.forEach { error ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (showCategoryChips) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(catId == null, { onCategory(null) }, label = { Text(stringResource(R.string.todas)) }) }
                    items(state.categories, key = { it.id }) { c ->
                        FilterChip(catId == c.id, { onCategory(c.id) }, label = { Text(c.name) })
                    }
                }
            }
        }
        if (prefs.showContinue && state.continueReading.isNotEmpty() && state.query.isBlank() && catId == null && state.genre == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                ContinueReading(state.continueReading, progress, onContinue, onForget)
            }
        }
        // Chips rápidos de tipo y servidor (resuelve duplicados Kavita vs Suwayomi)
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(state.filter == null, { onFilterKind(null) }, label = { Text(stringResource(R.string.todo)) }) }
                item { FilterChip(state.filter == MediaKind.MANGA, { onFilterKind(MediaKind.MANGA) }, label = { Text(stringResource(R.string.manga)) }) }
                item { FilterChip(state.filter == MediaKind.LIGHT_NOVEL, { onFilterKind(MediaKind.LIGHT_NOVEL) }, label = { Text(stringResource(R.string.novela)) }) }
                if (state.sources.size > 1) {
                    items(state.sources, key = { it.first }) { (id, label) ->
                        val active = prefs.sourceId == id
                        FilterChip(active, { onFilterSource(if (active) null else id) }, label = { Text(label) })
                    }
                }
            }
        }
        // Los filtros puestos, a la vista: si no, parecería que faltan series.
        if (narrowing.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(narrowing, key = { it.first }) { (label, without) ->
                        InputChip(
                            selected = true,
                            onClick = { onPrefs(without) },
                            label = { Text(label) },
                            trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.quitar), Modifier.size(InputChipDefaults.IconSize)) },
                        )
                    }
                }
            }
        }
        if (items.isEmpty() && !state.refreshing) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (state.query.isNotBlank() || prefs.hasFilters || prefs.kind != null || catId != null || state.genre != null)
                        stringResource(R.string.nada_coincide_con_la_busqueda_o)
                    else stringResource(R.string.la_biblioteca_esta_vacia),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(items, key = { it.series.id }) { item ->
            SeriesTile(
                item = item,
                prefs = prefs,
                selected = item.series.id in selectedIds,
                selecting = selecting,
                showSource = if (item.series.sourceId == LocalLibrary.SOURCE_ID) prefs.badgeLocal else prefs.badgeSource && state.sources.size > 1,
                travels = visible,
                onClick = { TappedCover.remember(item.series.id, item.series.cover); onOpenSeries(item.series.id) },
                onLongClick = { onLongClickSeries(item.series.id) },
                onToggleFav = { onToggleFav(item) },
                onOrganize = { onOrganize(item) },
            )
        }
    }
    // Las series van al final de la cuadrícula, detrás de los filtros.
    FastScroller(
        list = remember(grid) { grid.position() },
        label = { i -> items.getOrNull((i - (grid.layoutInfo.totalItemsCount - items.size)).coerceAtLeast(0))?.series?.title },
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

/** Los filtros de «Ver solo», estado y seguimiento que hay puestos, y cómo quitar cada uno. Los de «Ocultar» suelen quedarse así siempre. */
@Composable
private fun LibraryPrefs.narrowing(): List<Pair<String, (LibraryPrefs) -> LibraryPrefs>> = buildList {
    if (onlyUnread) add(stringResource(R.string.sin_leer) to { it.copy(onlyUnread = false) })
    if (onlyDownloaded) add(stringResource(R.string.con_descargas) to { it.copy(onlyDownloaded = false) })
    if (onlyFavorites) add(stringResource(R.string.favoritas) to { it.copy(onlyFavorites = false) })
    status?.let { s -> add(s.label() to { it.copy(status = null) }) }
    if (tracked != TriFilter.ALL) {
        add(stringResource(if (tracked == TriFilter.ONLY) R.string.vinculadas else R.string.sin_vincular) to { it.copy(tracked = TriFilter.ALL) })
    }
}

/** Una serie de la biblioteca según la vista elegida, con distintivos estilo Mihon y extras ReadEra. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SeriesTile(
    item: SeriesWithUnread,
    prefs: LibraryPrefs,
    selected: Boolean,
    selecting: Boolean,
    showSource: Boolean,
    /** Su portada va hasta la ficha al abrirla. */
    travels: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFav: () -> Unit,
    onOrganize: () -> Unit,
) {
    val s = item.series
    val unread = LibraryFilter.unread(item)
    val shared = if (travels) rememberSharedCover(s.id) else null
    val cover = Modifier.sharedCover(shared)
    val labels by animateFloatAsState(if (shared?.traveling == true) 0f else 1f, label = "etiquetas") // no se quedan flotando sin su portada
    when (prefs.display) {
        LibraryDisplay.LIST -> Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar))
                .semantics { this.selected = selected }
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = if (selecting) 12.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Cover(s.cover, s.title, cover.width(64.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true)
                if (selected) Icon(Icons.Default.CheckCircle, stringResource(R.string.seleccionada), Modifier.clip(CircleShape).background(Color.White), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = listOfNotNull(
                    s.authors.takeIf { it.isNotBlank() },
                    if (s.kind == MediaKind.MANGA) stringResource(R.string.manga) else stringResource(R.string.novela),
                    sourceLabel(s.sourceId).takeIf { showSource },
                    s.readingStatus?.label(),
                ).joinToString(" · ")
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.chapterCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(progress = { item.readFraction ?: 0f }, modifier = Modifier.weight(1f), drawStopIndicator = { })
                        Text("${item.chapterCount - item.unreadCount}/${item.chapterCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (prefs.badgeDownloaded && item.downloadedCount > 0 && s.sourceId != LocalLibrary.SOURCE_ID) {
                            Icon(Icons.Default.DownloadDone, stringResource(R.string.descargado), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (prefs.badgeUnread && unread > 0) UnreadPill(unread)
                    }
                }
            }
            if (!selecting) {
                Column {
                    IconButton(onClick = onToggleFav, modifier = Modifier.size(40.dp)) {
                        Icon(
                            if (s.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            stringResource(R.string.favorito),
                            Modifier.size(20.dp),
                            tint = if (s.favorite) FAVORITE else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onOrganize, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Outlined.Category, stringResource(R.string.estado_y_categorias), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        LibraryDisplay.COVER_ONLY, LibraryDisplay.COMPACT, LibraryDisplay.COMFORTABLE -> Column(
            Modifier.clip(TILE_SHAPE)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar))
                .semantics { this.selected = selected },
        ) {
            Box(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, COVER_SHAPE) else Modifier) {
                Cover(s.cover, s.title, cover.fillMaxWidth().aspectRatio(2f / 3f), decorative = prefs.display != LibraryDisplay.COVER_ONLY) // en las otras ya se lee el título
                if (prefs.display == LibraryDisplay.COMPACT) {
                    Text(
                        s.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().clip(COVER_SHAPE)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                            .padding(start = 10.dp, end = 10.dp, top = 28.dp, bottom = if (item.readFraction != null) 18.dp else 10.dp),
                    )
                }
                Box(Modifier.matchParentSize().graphicsLayer { alpha = labels }) {
                    CoverProgress(item.readFraction, Modifier.align(Alignment.BottomCenter))
                    if (prefs.badgeUnread && unread > 0) UnreadPill(unread, Modifier.align(Alignment.TopStart).padding(6.dp))
                    CornerIcons(
                        favorite = s.favorite,
                        downloaded = prefs.badgeDownloaded && item.downloadedCount > 0 && s.sourceId != LocalLibrary.SOURCE_ID,
                        source = if (showSource) LibraryViewModel.sourceShort(s.sourceId) else null,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    )
                }
                if (selected) {
                    Box(Modifier.matchParentSize().clip(COVER_SHAPE).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.CheckCircle, stringResource(R.string.seleccionada), Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
            if (prefs.display == LibraryDisplay.COMFORTABLE) {
                Text(s.title, Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Capítulos sin leer. */
@Composable
private fun UnreadPill(count: Int, modifier: Modifier = Modifier) = Text(
    "$count",
    modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp, vertical = 2.dp),
    style = MaterialTheme.typography.labelMedium,
    fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onPrimary,
)

/** Las esquinas de arriba, como la portada; las de abajo, casi rectas para no comerse el título. */
internal val TILE_SHAPE = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 6.dp, bottomEnd = 6.dp)
private val FAVORITE = Color(0xFFFF6B8B)

/** Favorita, descargada y servidor, juntos en una sola ficha para no llenar la portada de etiquetas. */
@Composable
private fun CornerIcons(favorite: Boolean, downloaded: Boolean, source: String?, modifier: Modifier) {
    if (!favorite && !downloaded && source == null) return
    Row(
        modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (favorite) Icon(Icons.Default.Favorite, stringResource(R.string.favorito), Modifier.size(14.dp), tint = FAVORITE)
        if (downloaded) Icon(Icons.Default.DownloadDone, stringResource(R.string.descargado), Modifier.size(14.dp), tint = Color.White)
        if (source != null) Text(source, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

