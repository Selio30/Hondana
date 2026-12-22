package dev.hondana.app.ui.library

import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.os.Build
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.LibraryExplore
import dev.hondana.app.data.LibrarySort
import dev.hondana.app.ui.OpenRequests
import dev.hondana.app.ui.label
import dev.hondana.app.ui.series.OrganizeSheet
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import dev.hondana.app.ui.components.EmptyState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.FilterAltOff
import dev.hondana.app.data.isAdult

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    onOpenSeries: (Long) -> Unit,
    onContinue: (seriesId: Long, chapterId: Long) -> Unit,
    onFind: (title: String) -> Unit,
    vm: LibraryViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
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

    val search: (Boolean) -> Unit = { searching = it; if (!it) vm.setQuery("") }
    BackHandler(enabled = selecting || searching || state.exploreGroup != null) {
        when {
            selecting -> selectedIds = emptySet()
            searching -> search(false)
            else -> vm.setExploreGroup(null)
        }
    }

    // Android 17+: sin ACCESS_LOCAL_NETWORK el sistema descarta las conexiones a servidores de la red local.
    val localNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.refresh()
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 37 &&
            ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED
        ) localNetwork.launch(LOCAL_NETWORK_PERMISSION)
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
                        IconButton(onClick = { selectedIds = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.cancelar_seleccion)) }
                    },
                    title = { Text("${selectedIds.size}") },
                    actions = {
                        IconButton(onClick = { selectedIds = state.series.map { it.series.id }.toSet() }) {
                            Icon(Icons.Default.SelectAll, stringResource(R.string.seleccionar_todo))
                        }
                        IconButton(onClick = {
                            val allIds = state.series.map { it.series.id }.toSet()
                            selectedIds = allIds - selectedIds
                        }) { Icon(Icons.Default.FlipToBack, stringResource(R.string.invertir_seleccion)) }
                        IconButton(onClick = { organizeTarget = selectedIds.toList() }) {
                            Icon(Icons.Default.Label, stringResource(R.string.estado_y_categorias))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        SearchPill(
                            active = searching,
                            query = state.query,
                            onQuery = vm::setQuery,
                            onActive = search,
                        )
                    },
                    actions = {
                        if (prefs.sort == LibrarySort.RANDOM) {
                            IconButton(onClick = vm::reshuffle) { Icon(Icons.Default.Shuffle, stringResource(R.string.mezclar)) }
                        }
                        IconButton(onClick = { showOptions = true }) {
                            BadgedBox(badge = { if (prefs.hasFilters) Badge() }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.ordenar_filtrar_y_vista))
                            }
                        }
                        Box {
                            var adding by remember { mutableStateOf(false) }
                            IconButton(onClick = { adding = true }) { Icon(Icons.Default.Add, stringResource(R.string.anadir)) }
                            DropdownMenu(adding, { adding = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.buscar_manga_o_novela)) },
                                    leadingIcon = { Icon(Icons.Default.Search, null) },
                                    onClick = { adding = false; onFind("") },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.abrir_archivo_del_movil_epub_cbz)) },
                                    leadingIcon = { Icon(Icons.Outlined.FileOpen, null) },
                                    onClick = { adding = false; openFiles.launch(LOCAL_FILE_TYPES) },
                                )
                            }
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
                            Icon(Icons.Default.Favorite, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.fav))
                        }
                        TextButton(onClick = { vm.batchMarkRead(selectedIds, true); selectedIds = emptySet() }) {
                            Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.leido))
                        }
                        TextButton(onClick = { vm.batchDownloadUnread(selectedIds); selectedIds = emptySet() }) {
                            Icon(Icons.Default.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.bajar))
                        }
                        TextButton(onClick = { organizeTarget = selectedIds.toList() }) {
                            Icon(Icons.Outlined.Category, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.categ))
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
                            label = { Text(stringResource(R.string.genero, g)) },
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
                    EmptyState(Icons.Default.CollectionsBookmark, stringResource(R.string.configura_kavita_o_suwayomi_en_mas))
                    return@PullToRefreshBox
                }

                if (state.hiddenByFilters) {
                    EmptyState(Icons.Default.FilterAltOff, stringResource(R.string.la_ocultan_los_filtros, state.query.trim())) {
                        Button(onClick = { vm.updatePrefs { it.withoutFilters() } }) { Text(stringResource(R.string.quitar_los_filtros)) }
                    }
                    return@PullToRefreshBox
                }

                if (state.query.isNotBlank() && state.series.isEmpty()) {
                    EmptyState(Icons.Default.Search, stringResource(R.string.no_hay_x_en_tu_biblioteca, state.query.trim())) {
                        Button(onClick = { onFind(state.query.trim()) }) { Text(stringResource(R.string.buscar_para_descargar)) }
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
                            visible = page == pagerState.settledPage,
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
            adult = state.allSeries.filter { it.series.id in ids }.let { list -> list.isNotEmpty() && list.all { it.series.isAdult } },
            onAdult = { vm.batchSetAdult(ids, it) },
            onStatus = { st -> vm.batchSetStatus(ids, st) },
            onToggle = { catId, member -> vm.batchAssignCategory(ids, catId, member) },
            onCreate = { name -> vm.createCategory(name, ids) },
            onDelete = vm::deleteCategory,
            onDismiss = { organizeTarget = null; selectedIds = emptySet() },
        )
    }
}

/** Tipos que ofrece el selector de archivos. Muchos gestores dan los CBZ como octet-stream. */
internal val LOCAL_FILE_TYPES = arrayOf(
    "application/epub+zip",
    "application/zip",
    "application/x-cbz",
    "application/vnd.comicbook+zip",
    "application/pdf",
    "application/octet-stream",
)

private const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** Buscar en la biblioteca, siempre a mano. Al tocarla se escribe en ella misma. */
@Composable
private fun SearchPill(active: Boolean, query: String, onQuery: (String) -> Unit, onActive: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    var tapped by remember { mutableStateOf(false) } // al volver de una ficha se sigue buscando, pero sin abrir el teclado
    LaunchedEffect(active) {
        if (active && tapped) focus.requestFocus()
        tapped = false
    }
    Row(
        Modifier.fillMaxWidth().padding(end = 4.dp).height(48.dp).clip(CircleShape).background(colors.surfaceContainerHigh)
            .then(if (active) Modifier else Modifier.clickable(role = Role.Button) { tapped = true; onActive(true) }).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.Search, null, tint = colors.onSurfaceVariant)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.buscar_series), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (active) {
                BasicTextField(
                    query, onQuery, Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
        }
        if (active) Icon(Icons.Default.Close, stringResource(R.string.cerrar), Modifier.clip(CircleShape).clickable { onActive(false) }, tint = colors.onSurfaceVariant)
    }
}
