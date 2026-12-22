package dev.hondana.app.ui.library

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.hondana.app.data.LibraryDisplay
import dev.hondana.app.data.LibraryFilter
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.ui.label
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.database.cover
import dev.hondana.core.model.MediaKind
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import dev.hondana.app.ui.FastScroller
import dev.hondana.app.ui.position
import androidx.compose.runtime.remember

// Rejilla y lista de la biblioteca, portadas y distintivos.

@Composable
internal fun LibraryGrid(
    items: List<SeriesWithUnread>,
    state: LibraryUi,
    catId: Long?,
    selectedIds: Set<Long>,
    selecting: Boolean,
    showCategoryChips: Boolean,
    onOpenSeries: (Long) -> Unit,
    onLongClickSeries: (Long) -> Unit,
    onContinue: (Long) -> Unit,
    onCategory: (Long?) -> Unit,
    onFilterKind: (MediaKind?) -> Unit,
    onFilterSource: (String?) -> Unit,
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

    val grid = rememberLazyGridState()
    LazyVerticalGrid(
        columns = columns,
        state = grid,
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
                Column {
                    Text(stringResource(R.string.widget_continue_title), style = MaterialTheme.typography.titleMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(state.continueReading, key = { it.id }) { series ->
                            ContinueCover(
                                title = series.title,
                                coverUrl = series.cover,
                                sourceId = if (prefs.badgeSource && state.sources.size > 1) series.sourceId else null,
                                modifier = Modifier.width(96.dp),
                            ) { onContinue(series.id) }
                        }
                    }
                }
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
        if (items.isEmpty() && !state.refreshing) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    if (state.query.isNotBlank() || prefs.hasFilters || catId != null || state.genre != null)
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
                showSource = prefs.badgeSource && (state.sources.size > 1 || item.series.sourceId == LocalLibrary.SOURCE_ID),
                onClick = { onOpenSeries(item.series.id) },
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

/** Una serie de la biblioteca según la vista elegida, con distintivos estilo Mihon y extras ReadEra. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SeriesTile(
    item: SeriesWithUnread,
    prefs: LibraryPrefs,
    selected: Boolean,
    selecting: Boolean,
    showSource: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFav: () -> Unit,
    onOrganize: () -> Unit,
) {
    val s = item.series
    val unread = LibraryFilter.unread(item)
    val selectedBorder = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier
    val cornerBadges: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.clip(RoundedCornerShape(6.dp))) {
            if (prefs.badgeDownloaded && item.downloadedCount > 0 && s.sourceId != LocalLibrary.SOURCE_ID) {
                Box(Modifier.background(MaterialTheme.colorScheme.tertiary).padding(horizontal = 5.dp, vertical = 2.dp)) {
                    Text(
                        item.downloadedCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (prefs.badgeUnread && unread > 0) {
                Box(Modifier.background(MaterialTheme.colorScheme.primary).padding(horizontal = 5.dp, vertical = 2.dp)) {
                    Text(
                        unread.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
    val sourceBadge: @Composable () -> Unit = {
        if (showSource || (prefs.badgeLocal && s.sourceId == LocalLibrary.SOURCE_ID)) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(sourceColor(s.sourceId))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    LibraryViewModel.sourceShort(s.sourceId),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    when (prefs.display) {
        LibraryDisplay.LIST -> {
            val readCount = (item.chapterCount - item.unreadCount).coerceAtLeast(0)
            val progress = if (item.chapterCount > 0) readCount.toFloat() / item.chapterCount else 0f
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLow)
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar)).semantics { this.selected = selected }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    AsyncImage(
                        model = s.cover, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(62.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)),
                    )
                    if (selected) {
                        Icon(
                            Icons.Default.CheckCircle, stringResource(R.string.seleccionada), tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).background(Color.White, RoundedCornerShape(50)),
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (s.authors.isNotBlank()) {
                        Text(s.authors, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val detail = listOfNotNull(
                        LibraryViewModel.sourceLabel(s.sourceId),
                        if (s.kind == MediaKind.MANGA) stringResource(R.string.manga) else stringResource(R.string.novela),
                        s.readingStatus?.label(),
                        if (item.chapterCount > 0) "$readCount/${item.chapterCount}" else null,
                    ).joinToString(" · ")
                    Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.chapterCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        )
                    }
                    if (!selecting) {
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onToggleFav, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    if (s.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    stringResource(R.string.favorito),
                                    tint = if (s.favorite) Color(0xFFE91E63) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = onOrganize, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Category, stringResource(R.string.estado_y_categorias), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            cornerBadges()
                        }
                    }
                }
            }
        }
        LibraryDisplay.COVER_ONLY -> Box(
            Modifier.clip(RoundedCornerShape(8.dp)).then(selectedBorder).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar)).semantics { this.selected = selected },
        ) {
            AsyncImage(
                model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { cornerBadges() }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { sourceBadge() }
            if (selected) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
        }
        LibraryDisplay.COMPACT -> Box(
            Modifier.clip(RoundedCornerShape(8.dp)).then(selectedBorder).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar)).semantics { this.selected = selected },
        ) {
            AsyncImage(
                model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { cornerBadges() }
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (s.favorite) Icon(Icons.Default.Favorite, stringResource(R.string.favorito), tint = Color(0xFFE91E63), modifier = Modifier.size(14.dp))
                sourceBadge()
            }
            Text(
                s.title,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
                    .padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 6.dp),
            )
            if (selected) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
        }
        LibraryDisplay.COMFORTABLE -> Column(
            Modifier.clip(RoundedCornerShape(8.dp)).then(selectedBorder).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar)).semantics { this.selected = selected },
        ) {
            Box {
                AsyncImage(
                    model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
                )
                Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { cornerBadges() }
                Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (s.favorite) Icon(Icons.Default.Favorite, stringResource(R.string.favorito), tint = Color(0xFFE91E63), modifier = Modifier.size(14.dp))
                    sourceBadge()
                }
                if (selected) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
            }
            Text(s.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

internal fun sourceColor(sourceId: String): Color = when (sourceId) {
    "kavita" -> Color(0xFF2E7D32)
    "suwayomi" -> Color(0xFF1565C0)
    LocalLibrary.SOURCE_ID -> Color(0xFF6A1B9A)
    else -> Color(0xFF455A64)
}

@Composable
internal fun ContinueCover(title: String, coverUrl: String?, sourceId: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box {
            AsyncImage(
                model = coverUrl,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            if (sourceId != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(sourceColor(sourceId))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(LibraryViewModel.sourceShort(sourceId), style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.Bold)
                }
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
