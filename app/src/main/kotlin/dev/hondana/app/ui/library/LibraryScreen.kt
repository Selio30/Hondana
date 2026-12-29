package dev.hondana.app.ui.library

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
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
import dev.hondana.app.ui.components.SelectionBar
import dev.hondana.app.ui.label
import dev.hondana.app.ui.series.OrganizeSheet
import dev.hondana.app.ui.series.confirmingReset
import kotlinx.coroutines.delay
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
import androidx.compose.ui.text.style.TextAlign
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

    val search: (Boolean) -> Unit = { searching = it; if (!it) vm.setQuery("") }
    LaunchedEffect(Unit) {
        OpenRequests.genre.filterNotNull().collect { g ->
            OpenRequests.genre.value = null
            search(false) // si no, solo saldrían las que además coincidan con lo que se buscaba
            vm.setGenre(g)
            vm.setCategory(null)
            vm.setExplore(LibraryExplore.SERIES)
        }
    }

    BackHandler(enabled = selecting || searching || state.genre != null || state.explore != LibraryExplore.SERIES) {
        when {
            selecting -> selectedIds = emptySet()
            searching -> search(false)
            state.exploreGroup != null -> vm.setExploreGroup(null)
            state.genre != null -> vm.setGenre(null)
            else -> vm.setExplore(LibraryExplore.SERIES)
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

    // Con un servidor caído se vuelve a probar solo, cada vez más de tarde en tarde: si no, el aviso seguiría puesto cuando ya contesta.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.errors.isNotEmpty()) {
        if (state.errors.isEmpty()) return@LaunchedEffect
        var wait = RETRY_FIRST_MS
        var back = false
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (back) vm.refresh(quiet = true) // se vuelve a la app, quizá tras arreglar la conexión
            back = true
            while (true) {
                delay(wait)
                wait = (wait * 2).coerceAtMost(RETRY_LAST_MS)
                vm.refresh(quiet = true)
            }
        }
    }

    val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val import = vm.import(uris)
        scope.launch { import.await()?.let(onOpenSeries) } // solo si se sigue en la biblioteca
    }

    val prefs = state.prefs
    val useTabs = prefs.categoryTabs && state.categories.isNotEmpty() && state.explore == LibraryExplore.SERIES && state.genre == null
    val tabItems = remember(state.categories) { listOf<Pair<Long?, String>>(null to "Todas") + state.categories.map { it.id to it.name } }
    val pagerState = rememberPagerState(initialPage = 0) { tabItems.size.coerceAtLeast(1) }

    val searchHidden = state.searchHidden
    val nothingFound = state.query.isNotBlank() && state.series.isEmpty()
    // Cuando no sale nada en su lugar hay un aviso, y unas páginas que no están en pantalla no se pueden mover.
    val showPager = useTabs && !state.noSources && !nothingFound
    val categoryTab = tabItems.indexOfFirst { it.first == state.category }.coerceAtLeast(0)
    LaunchedEffect(state.category, tabItems, showPager) {
        if (showPager && categoryTab != pagerState.currentPage) pagerState.scrollToPage(categoryTab)
    }
    LaunchedEffect(pagerState.currentPage, showPager) {
        if (showPager) {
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
                        IconButton(onClick = { selectedIds = state.shown.map { it.series.id }.toSet() }) {
                            Icon(Icons.Default.SelectAll, stringResource(R.string.seleccionar_todo))
                        }
                        IconButton(onClick = {
                            val allIds = state.shown.map { it.series.id }.toSet()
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
                SelectionBar {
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
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // Pestañas deslizables de categorías (estilo Mihon)
            if (useTabs) {
                val selectedTab = (if (showPager) pagerState.currentPage else categoryTab).coerceIn(0, tabItems.lastIndex)
                PrimaryScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    edgePadding = 12.dp,
                ) {
                    tabItems.forEachIndexed { index, (catId, name) ->
                        val count = if (prefs.showTabCount) " (${state.countForCategory(catId)})" else ""
                        Tab(
                            selected = selectedTab == index,
                            onClick = { if (showPager) scope.launch { pagerState.animateScrollToPage(index) } else vm.setCategory(catId) },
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

                if (searchHidden != null) {
                    val (text, button) = when (searchHidden) {
                        Hidden.PLACE -> R.string.esta_en_otra_parte to R.string.ver_toda_la_biblioteca
                        Hidden.FILTERS -> R.string.la_ocultan_los_filtros to R.string.quitar_los_filtros
                        Hidden.ADULT -> R.string.la_oculta_mas_18 to R.string.mostrar_las_mas_18
                    }
                    val only = state.onlyAdult
                    EmptyState(Icons.Default.FilterAltOff, stringResource(text, state.query.trim())) {
                        if (only == null) {
                            Button(onClick = vm::revealSearch) { Text(stringResource(button)) }
                        } else {
                            // Abrirla no cambia nada. Lo otro vale para toda la app, así que va después.
                            Button(onClick = { onOpenSeries(only.id) }) { Text(stringResource(R.string.abrir_x, only.title), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
                            TextButton(onClick = vm::revealSearch) { Text(stringResource(button)) }
                        }
                    }
                    return@PullToRefreshBox
                }

                if (nothingFound) {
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
                            onForget = vm::forget,
                            onContinue = { sId ->
                                scope.launch {
                                    val chapter = vm.chapterToContinue(sId)
                                    if (chapter != null) onContinue(sId, chapter.id) else onOpenSeries(sId)
                                }
                            },
                            onCategory = vm::setCategory,
                            onFilterKind = vm::setFilter,
                            onFilterSource = { src -> vm.updatePrefs { it.copy(sourceId = src) } }, onPrefs = vm::updatePrefs,
                            onToggleFav = { vm.toggleFavorite(it.series.id, it.series.favorite) },
                            onOrganize = { organizeTarget = listOf(it.series.id) },
                        )
                    }
                } else {
                    LibraryGrid(
                        items = state.shown,
                        state = state,
                        catId = state.category,
                        selectedIds = selectedIds,
                        selecting = selecting,
                        showCategoryChips = state.categories.isNotEmpty() && !prefs.categoryTabs,
                        onOpenSeries = { id -> if (selecting) toggleSelect(id) else onOpenSeries(id) },
                        onLongClickSeries = toggleSelect,
                        onForget = vm::forget,
                        onContinue = { sId ->
                            scope.launch {
                                val chapter = vm.chapterToContinue(sId)
                                if (chapter != null) onContinue(sId, chapter.id) else onOpenSeries(sId)
                            }
                        },
                        onCategory = vm::setCategory,
                        onFilterKind = vm::setFilter,
                        onFilterSource = { src -> vm.updatePrefs { it.copy(sourceId = src) } }, onPrefs = vm::updatePrefs,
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
        val chosen = state.allSeries.filter { it.series.id in ids }
        val statuses = chosen.map { it.series.readingStatus }.distinct()
        val someCategories = chosen.flatMapTo(HashSet()) { it.categories }
        OrganizeSheet(
            status = statuses.singleOrNull(),
            mixedStatus = statuses.size > 1,
            categories = state.categories,
            selected = someCategories.filterTo(HashSet()) { c -> chosen.all { c in it.categories } },
            partial = someCategories,
            adult = chosen.isNotEmpty() && chosen.all { it.series.isAdult },
            onAdult = { vm.batchSetAdult(ids, it) },
            onStatus = confirmingReset(chosen.sumOf { it.chapterCount - it.unreadCount }) { st -> vm.batchSetStatus(ids, st) },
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

/** Cada cuánto se vuelve a probar con un servidor que no contesta. */
private const val RETRY_FIRST_MS = 30_000L
private const val RETRY_LAST_MS = 5 * 60_000L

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
            // Lo escrito se enseña al momento: si espera a que vuelva del modelo, al teclear deprisa alguna letra acaba en otro sitio.
            var typed by remember(active) { mutableStateOf(if (tapped) "" else query) }
            if (typed.isEmpty()) {
                Text(stringResource(R.string.buscar_series), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (active) {
                val keyboard = LocalSoftwareKeyboardController.current
                BasicTextField(
                    typed, { typed = it; onQuery(it) }, Modifier.fillMaxWidth().focusRequester(focus),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }), // ya se busca al escribir: que deje ver lo que ha salido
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
