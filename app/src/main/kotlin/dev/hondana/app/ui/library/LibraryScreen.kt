package dev.hondana.app.ui.library

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.hondana.app.data.LibraryDisplay
import dev.hondana.app.data.LibraryExplore
import dev.hondana.app.data.LibraryFilter
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LibrarySort
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.TriFilter
import dev.hondana.app.ui.OpenRequests
import dev.hondana.app.ui.label
import dev.hondana.app.ui.series.OrganizeSheet
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.database.cover
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    onOpenSeries: (Long) -> Unit,
    onContinue: (seriesId: Long, chapterId: Long) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenSettings: () -> Unit,
    vm: LibraryViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var organizeTarget by remember { mutableStateOf<List<Long>?>(null) }
    val selecting = selectedIds.isNotEmpty()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        OpenRequests.genre.filterNotNull().collect { g ->
            OpenRequests.genre.value = null
            vm.setGenre(g)
            vm.setCategory(null)
            vm.setExplore(LibraryExplore.SERIES)
        }
    }

    BackHandler(enabled = selecting || state.exploreGroup != null) {
        if (selecting) selectedIds = emptySet() else vm.setExploreGroup(null)
    }

    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            Toast.makeText(context, "Importando…", Toast.LENGTH_SHORT).show()
            val (message, seriesId) = vm.import(uris)
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            seriesId?.let(onOpenSeries)
        }
    }

    val prefs = state.prefs
    val useTabs = prefs.categoryTabs && state.categories.isNotEmpty() && state.explore == LibraryExplore.SERIES && state.genre == null
    val tabItems = remember(state.categories) { listOf<Pair<Long?, String>>(null to "Todas") + state.categories.map { it.id to it.name } }
    val pagerState = rememberPagerState(initialPage = 0) { tabItems.size.coerceAtLeast(1) }

    LaunchedEffect(state.category, tabItems) {
        if (useTabs) {
            val idx = tabItems.indexOfFirst { it.first == state.category }.coerceAtLeast(0)
            if (idx != pagerState.currentPage) pagerState.scrollToPage(idx)
        }
    }
    LaunchedEffect(pagerState.currentPage, useTabs) {
        if (useTabs) {
            val targetCat = tabItems.getOrNull(pagerState.currentPage)?.first
            if (targetCat != state.category) vm.setCategory(targetCat)
        }
    }

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) { Icon(Icons.Default.Close, "Cancelar selección") }
                    },
                    title = { Text("${selectedIds.size}") },
                    actions = {
                        IconButton(onClick = { selectedIds = state.series.map { it.series.id }.toSet() }) {
                            Icon(Icons.Default.SelectAll, "Seleccionar todo")
                        }
                        IconButton(onClick = {
                            val allIds = state.series.map { it.series.id }.toSet()
                            selectedIds = allIds - selectedIds
                        }) { Icon(Icons.Default.FlipToBack, "Invertir selección") }
                        IconButton(onClick = { organizeTarget = selectedIds.toList() }) {
                            Icon(Icons.Default.Label, "Estado y categorías")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        if (searching) {
                            OutlinedTextField(
                                value = state.query,
                                onValueChange = vm::setQuery,
                                placeholder = { Text("Buscar título, autor o género") },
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
                        if (prefs.sort == LibrarySort.RANDOM) {
                            IconButton(onClick = vm::reshuffle) { Icon(Icons.Default.Shuffle, "Mezclar") }
                        }
                        IconButton(onClick = { showOptions = true }) {
                            BadgedBox(badge = { if (prefs.hasFilters) Badge() }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, "Ordenar, filtrar y vista")
                            }
                        }
                        IconButton(onClick = { openFiles.launch(LOCAL_FILE_TYPES) }) {
                            Icon(Icons.Outlined.FileOpen, "Abrir archivo del móvil (EPUB, CBZ o PDF)")
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selecting) {
                Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        TextButton(onClick = { vm.batchSetFavorite(selectedIds, true); selectedIds = emptySet() }) {
                            Icon(Icons.Default.Favorite, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Fav.")
                        }
                        TextButton(onClick = { vm.batchMarkRead(selectedIds, true); selectedIds = emptySet() }) {
                            Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Leído")
                        }
                        TextButton(onClick = { vm.batchDownloadUnread(selectedIds); selectedIds = emptySet() }) {
                            Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Bajar")
                        }
                        TextButton(onClick = { organizeTarget = selectedIds.toList() }) {
                            Icon(Icons.Outlined.Category, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Categ.")
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // Pestañas deslizables de categorías (estilo Mihon)
            if (useTabs) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = pagerState.currentPage.coerceIn(0, tabItems.lastIndex),
                    edgePadding = 12.dp,
                ) {
                    tabItems.forEachIndexed { index, (catId, name) ->
                        val count = if (prefs.showTabCount) " (${state.countForCategory(catId)})" else ""
                        Tab(
                            selected = pagerState.currentPage == index,
                            onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                            text = { Text("$name$count", maxLines = 1) },
                        )
                    }
                }
            }

            // Chips rápidos de género o grupo de exploración
            if (state.genre != null || state.exploreGroup != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.genre?.let { g ->
                        FilterChip(
                            selected = true,
                            onClick = { vm.setGenre(null) },
                            label = { Text("Género: $g") },
                            trailingIcon = { Icon(Icons.Default.Close, null, Modifier.size(16.dp)) },
                        )
                    }
                    state.exploreGroup?.let { grp ->
                        FilterChip(
                            selected = true,
                            onClick = { vm.setExploreGroup(null) },
                            label = { Text("${state.explore.label()}: $grp") },
                            trailingIcon = { Icon(Icons.Default.Close, null, Modifier.size(16.dp)) },
                        )
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { vm.refresh() },
                modifier = Modifier.weight(1f).fillMaxSize(),
            ) {
                if (state.noSources) {
                    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
                        Text("Configura Kavita o Suwayomi en Más → Ajustes, o abre un EPUB, CBZ o PDF del móvil con el botón de archivo.")
                    }
                    return@PullToRefreshBox
                }

                // Modos de exploración por Autor / Formato / Colección (estilo ReadEra)
                if (state.explore != LibraryExplore.SERIES && state.exploreGroup == null) {
                    ExploreList(
                        all = state.series,
                        mode = state.explore,
                        onPickGroup = vm::setExploreGroup,
                        onBackToSeries = { vm.setExplore(LibraryExplore.SERIES) },
                    )
                    return@PullToRefreshBox
                }

                val toggleSelect: (Long) -> Unit = { id ->
                    selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                }

                if (useTabs) {
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        val catId = tabItems.getOrNull(page)?.first
                        LibraryGrid(
                            items = state.forCategory(catId),
                            state = state,
                            catId = catId,
                            selectedIds = selectedIds,
                            selecting = selecting,
                            showCategoryChips = false,
                            onOpenSeries = { id -> if (selecting) toggleSelect(id) else onOpenSeries(id) },
                            onLongClickSeries = toggleSelect,
                            onContinue = { sId ->
                                scope.launch {
                                    val chapter = vm.chapterToContinue(sId)
                                    if (chapter != null) onContinue(sId, chapter.id) else onOpenSeries(sId)
                                }
                            },
                            onCategory = vm::setCategory,
                            onFilterKind = vm::setFilter,
                            onFilterSource = { src -> vm.updatePrefs { it.copy(sourceId = src) } },
                            onToggleFav = { vm.toggleFavorite(it.series.id, it.series.favorite) },
                            onOrganize = { organizeTarget = listOf(it.series.id) },
                        )
                    }
                } else {
                    val items = if (state.exploreGroup != null) {
                        filterByExploreGroup(state.series, state.explore, state.exploreGroup!!)
                    } else state.series
                    LibraryGrid(
                        items = items,
                        state = state,
                        catId = state.category,
                        selectedIds = selectedIds,
                        selecting = selecting,
                        showCategoryChips = state.categories.isNotEmpty() && !prefs.categoryTabs,
                        onOpenSeries = { id -> if (selecting) toggleSelect(id) else onOpenSeries(id) },
                        onLongClickSeries = toggleSelect,
                        onContinue = { sId ->
                            scope.launch {
                                val chapter = vm.chapterToContinue(sId)
                                if (chapter != null) onContinue(sId, chapter.id) else onOpenSeries(sId)
                            }
                        },
                        onCategory = vm::setCategory,
                        onFilterKind = vm::setFilter,
                        onFilterSource = { src -> vm.updatePrefs { it.copy(sourceId = src) } },
                        onToggleFav = { vm.toggleFavorite(it.series.id, it.series.favorite) },
                        onOrganize = { organizeTarget = listOf(it.series.id) },
                    )
                }
            }
        }
    }

    if (showOptions) {
        LibraryOptionsSheet(
            prefs = prefs,
            explore = state.explore,
            sources = state.sources,
            onExplore = vm::setExplore,
            onChange = vm::updatePrefs,
            onDismiss = { showOptions = false },
        )
    }

    organizeTarget?.let { ids ->
        val single = ids.singleOrNull()?.let { id -> state.allSeries.firstOrNull { it.series.id == id } }
        OrganizeSheet(
            status = single?.series?.readingStatus,
            categories = state.categories,
            selected = single?.categories.orEmpty(),
            onStatus = { st -> vm.batchSetStatus(ids, st) },
            onToggle = { catId, member -> vm.batchAssignCategory(ids, catId, member) },
            onCreate = { name -> vm.createCategory(name, ids) },
            onDelete = vm::deleteCategory,
            onDismiss = { organizeTarget = null; selectedIds = emptySet() },
        )
    }
}

@Composable
private fun LibraryGrid(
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

    LazyVerticalGrid(
        columns = columns,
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
                    item { FilterChip(catId == null, { onCategory(null) }, label = { Text("Todas") }) }
                    items(state.categories, key = { it.id }) { c ->
                        FilterChip(catId == c.id, { onCategory(c.id) }, label = { Text(c.name) })
                    }
                }
            }
        }
        if (prefs.showContinue && state.continueReading.isNotEmpty() && state.query.isBlank() && catId == null && state.genre == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("Seguir leyendo", style = MaterialTheme.typography.titleMedium)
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
                item { FilterChip(state.filter == null, { onFilterKind(null) }, label = { Text("Todo") }) }
                item { FilterChip(state.filter == MediaKind.MANGA, { onFilterKind(MediaKind.MANGA) }, label = { Text("Manga") }) }
                item { FilterChip(state.filter == MediaKind.LIGHT_NOVEL, { onFilterKind(MediaKind.LIGHT_NOVEL) }, label = { Text("Novela") }) }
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
                        "Nada coincide con la búsqueda o los filtros."
                    else "La biblioteca está vacía.",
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
}

/** Una serie de la biblioteca según la vista elegida, con distintivos estilo Mihon y extras ReadEra. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeriesTile(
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
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Seleccionar").semantics { this.selected = selected }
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
                            Icons.Default.CheckCircle, "Seleccionada", tint = MaterialTheme.colorScheme.primary,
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
                        if (s.kind == MediaKind.MANGA) "Manga" else "Novela",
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
                                    "Favorito",
                                    tint = if (s.favorite) Color(0xFFE91E63) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = onOrganize, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Category, "Estado y categorías", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            cornerBadges()
                        }
                    }
                }
            }
        }
        LibraryDisplay.COVER_ONLY -> Box(
            Modifier.clip(RoundedCornerShape(8.dp)).then(selectedBorder).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Seleccionar").semantics { this.selected = selected },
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
            Modifier.clip(RoundedCornerShape(8.dp)).then(selectedBorder).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Seleccionar").semantics { this.selected = selected },
        ) {
            AsyncImage(
                model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
            )
            Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { cornerBadges() }
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (s.favorite) Icon(Icons.Default.Favorite, "Favorito", tint = Color(0xFFE91E63), modifier = Modifier.size(14.dp))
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
            Modifier.clip(RoundedCornerShape(8.dp)).then(selectedBorder).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Seleccionar").semantics { this.selected = selected },
        ) {
            Box {
                AsyncImage(
                    model = s.cover, contentDescription = s.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)),
                )
                Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { cornerBadges() }
                Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (s.favorite) Icon(Icons.Default.Favorite, "Favorito", tint = Color(0xFFE91E63), modifier = Modifier.size(14.dp))
                    sourceBadge()
                }
                if (selected) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
            }
            Text(s.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

private fun sourceColor(sourceId: String): Color = when (sourceId) {
    "kavita" -> Color(0xFF2E7D32)
    "suwayomi" -> Color(0xFF1565C0)
    LocalLibrary.SOURCE_ID -> Color(0xFF6A1B9A)
    else -> Color(0xFF455A64)
}

@Composable
private fun ContinueCover(title: String, coverUrl: String?, sourceId: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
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

@Composable
private fun ExploreList(
    all: List<SeriesWithUnread>,
    mode: LibraryExplore,
    onPickGroup: (String) -> Unit,
    onBackToSeries: () -> Unit,
) {
    val groups = remember(all, mode) {
        val map = linkedMapOf<String, Int>()
        for (item in all) {
            val keys = exploreKeys(item, mode)
            for (k in keys) map[k] = (map[k] ?: 0) + 1
        }
        map.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Agrupado: ${mode.label()}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = onBackToSeries) { Text("Ver series") }
            }
            HorizontalDivider()
        }
        items(groups, key = { it.key }) { (name, count) ->
            ListItem(
                headlineContent = { Text(name) },
                trailingContent = { Badge { Text(count.toString()) } },
                modifier = Modifier.clickable { onPickGroup(name) },
            )
        }
    }
}

private fun exploreKeys(item: SeriesWithUnread, mode: LibraryExplore): List<String> = when (mode) {
    LibraryExplore.SERIES -> listOf(item.series.title)
    LibraryExplore.AUTHORS -> item.series.authors.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Autor desconocido") }
    LibraryExplore.FORMATS -> listOf(if (item.series.kind == MediaKind.MANGA) "Manga / Cómic" else "Novela ligera (EPUB)")
    LibraryExplore.COLLECTIONS -> item.series.genres.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Sin género") }
}

private fun filterByExploreGroup(items: List<SeriesWithUnread>, mode: LibraryExplore, group: String): List<SeriesWithUnread> =
    items.filter { group in exploreKeys(it, mode) }

/** Orden, filtros, vista, columnas y distintivos de la biblioteca. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryOptionsSheet(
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
            OptionTitle("Explorar por")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryExplore.entries.forEach { m ->
                    FilterChip(explore == m, { onExplore(m); onDismiss() }, label = { Text(m.label()) })
                }
            }

            OptionTitle("Ordenar por")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibrarySort.entries.forEach { sort ->
                    FilterChip(prefs.sort == sort, { onChange { it.copy(sort = sort) } }, label = { Text(sort.label()) })
                }
            }
            OptionSwitch("Orden inverso", prefs.descending) { v -> onChange { it.copy(descending = v) } }

            if (sources.size > 1) {
                OptionTitle("Fuente / Servidor")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(prefs.sourceId == null, { onChange { it.copy(sourceId = null) } }, label = { Text("Todas") })
                    sources.forEach { (id, label) ->
                        FilterChip(prefs.sourceId == id, { onChange { it.copy(sourceId = id) } }, label = { Text(label) })
                    }
                }
            }

            OptionTitle("Estado")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(prefs.status == null, { onChange { it.copy(status = null) } }, label = { Text("Todos") })
                ReadingStatus.entries.forEach { st ->
                    FilterChip(prefs.status == st, { onChange { it.copy(status = st) } }, label = { Text(st.label()) })
                }
            }

            OptionTitle("Seguimiento (MAL)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TriFilter.entries.forEach { t ->
                    val label = when (t) {
                        TriFilter.ALL -> "Todas"
                        TriFilter.ONLY -> "Vinculadas"
                        TriFilter.EXCLUDE -> "Sin vincular"
                    }
                    FilterChip(prefs.tracked == t, { onChange { it.copy(tracked = t) } }, label = { Text(label) })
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
            OptionSwitch("Mostrar «Seguir leyendo»", prefs.showContinue) { v -> onChange { it.copy(showContinue = v) } }
            OptionSwitch("Pestañas deslizables de categorías", prefs.categoryTabs) { v -> onChange { it.copy(categoryTabs = v) } }
            if (prefs.categoryTabs) {
                OptionSwitch("Mostrar contador en las pestañas", prefs.showTabCount) { v -> onChange { it.copy(showTabCount = v) } }
            }

            OptionTitle("Distintivos")
            OptionSwitch("Sin leer", prefs.badgeUnread) { v -> onChange { it.copy(badgeUnread = v) } }
            OptionSwitch("Descargados", prefs.badgeDownloaded) { v -> onChange { it.copy(badgeDownloaded = v) } }
            OptionSwitch("Servidor (K / S / L)", prefs.badgeSource) { v -> onChange { it.copy(badgeSource = v) } }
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
    LibrarySort.TRACKER_SCORE -> "Nota MAL"
    LibrarySort.TOTAL_CHAPTERS -> "Total capítulos"
    LibrarySort.RANDOM -> "Aleatorio"
}

private fun LibraryDisplay.label() = when (this) {
    LibraryDisplay.COMFORTABLE -> "Cuadrícula"
    LibraryDisplay.COMPACT -> "Compacta"
    LibraryDisplay.COVER_ONLY -> "Solo portada"
    LibraryDisplay.LIST -> "Lista"
}

private fun LibraryExplore.label() = when (this) {
    LibraryExplore.SERIES -> "Series"
    LibraryExplore.AUTHORS -> "Autores"
    LibraryExplore.FORMATS -> "Formatos"
    LibraryExplore.COLLECTIONS -> "Géneros"
}

/** Tipos que ofrece el selector de archivos. Muchos gestores dan los CBZ como octet-stream. */
private val LOCAL_FILE_TYPES = arrayOf(
    "application/epub+zip",
    "application/zip",
    "application/x-cbz",
    "application/vnd.comicbook+zip",
    "application/pdf",
    "application/octet-stream",
)
