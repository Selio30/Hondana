package dev.hondana.app.ui.series

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import dev.hondana.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.TrackProgress
import dev.hondana.app.data.VolumeCovers
import dev.hondana.app.ui.components.ConfirmDialog
import dev.hondana.app.ui.components.SelectionBar
import dev.hondana.app.ui.components.focusOnShow
import dev.hondana.app.ui.components.label
import dev.hondana.core.model.runCatchingCancellable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.ui.theme.CoverColor
import dev.hondana.core.database.cover
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import dev.hondana.app.ui.FastScroller
import dev.hondana.app.ui.position
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.itemsIndexed
import dev.hondana.app.ui.components.groupedRow
import dev.hondana.app.ui.components.TappedCover
import dev.hondana.app.data.isAdult
import dev.hondana.app.data.sourceLabel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SeriesScreen(
    seriesId: Long,
    onBack: () -> Unit,
    onRead: (chapterId: Long, autoSpeak: Boolean) -> Unit,
    onGenreClick: (String) -> Unit = {},
    /** Volver a leer uno ya leído: un libro que se quedó por el final empieza otra vez. */
    onReadAgain: (chapterId: Long, autoSpeak: Boolean) -> Unit = onRead,
    vm: SeriesViewModel = koinViewModel { parametersOf(seriesId) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val track by vm.track.collectAsStateWithLifecycle()
    val links by vm.links.collectAsStateWithLifecycle()
    var openTracker by remember { mutableStateOf<String?>(null) }
    var openOwn by remember { mutableStateOf(false) }
    // Si el servicio no dice de cuántos capítulos es la obra, se compara con lo que hay en la biblioteca.
    val latestChapter = remember(state.chapters) { state.chapters.maxOfOrNull { it.number }?.toInt()?.takeIf { it in 1..9_999 } }
    val series = state.series
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedCategories by vm.seriesCategories.collectAsStateWithLifecycle()

    var searchingTrack by remember { mutableStateOf(false) }
    var organizing by remember { mutableStateOf(false) }
    var filteringChapters by remember { mutableStateOf(false) }
    var searchingChapters by rememberSaveable { mutableStateOf(false) } // al volver del lector se sigue buscando lo mismo, y tiene que verse
    var editingNotes by rememberSaveable { mutableStateOf(false) }
    var editingMeta by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var deletingLeftovers by remember { mutableStateOf(false) }
    var deletingAll by remember { mutableStateOf(false) }
    var selectedChapterIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val selecting = selectedChapterIds.isNotEmpty()

    BackHandler(enabled = selecting || searchingChapters) {
        if (selecting) selectedChapterIds = emptySet()
        else { searchingChapters = false; vm.setChapterQuery("") }
    }

    // Color dinámico extraído de la portada (estilo Material You / Mihon)
    val baseScheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val cover = series?.cover ?: TappedCover.of(seriesId)
    var coverAccent by remember(cover) { mutableStateOf(CoverColor.known(cover)) }
    LaunchedEffect(cover) { if (cover != null) coverAccent = runCatchingCancellable { CoverColor.of(context, cover) }.getOrNull() }
    val screenScheme = remember(baseScheme, coverAccent, state.appPrefs.dynamicCoverColor) {
        coverAccent?.takeIf { state.appPrefs.dynamicCoverColor }?.let { CoverColor.accentScheme(baseScheme, it) } ?: baseScheme
    }

    MaterialTheme(colorScheme = screenScheme) {
        if (organizing && series != null) {
            OrganizeSheet(
                status = series.readingStatus,
                categories = categories,
                selected = selectedCategories,
                adult = series.isAdult,
                onAdult = vm::setAdult,
                onStatus = confirmingReset(state.readCount, vm::setReadingStatus),
                onToggle = { id, member -> vm.setCategory(id, member) },
                onCreate = vm::createCategory,
                onDelete = vm::deleteCategory,
                onDismiss = { organizing = false },
            )
        }
        if (filteringChapters) {
            ChapterSettingsSheet(
                prefs = state.chapterPrefs,
                hasTomes = state.canGroup,
                onChange = vm::updateChapterPrefs,
                onSetDefault = vm::setChapterPrefsAsDefault,
                onReset = vm::resetChapterPrefs,
                onDismiss = { filteringChapters = false },
            )
        }
        if (deletingLeftovers) {
            ConfirmDialog(
                stringResource(R.string.borrar_los_que_no_estan_en_el_servidor), stringResource(R.string.borrar_los_que_no_estan_en_el_servidor_detalle), stringResource(R.string.borrar),
                onConfirm = { vm.deleteLeftovers() }, onDismiss = { deletingLeftovers = false },
            )
        }
        if (deletingAll) {
            val lost = state.leftovers.count { it.downloadedPath != null }
            ConfirmDialog(
                stringResource(R.string.borrar_lo_descargado_de_esta_serie),
                if (lost == 0) stringResource(R.string.borrar_lo_descargado_de_esta_serie_detalle) else pluralStringResource(R.plurals.borrar_lo_descargado_que_no_esta_en_el_servidor, lost, lost),
                stringResource(R.string.borrar),
                onConfirm = { vm.deleteAllDownloads() }, onDismiss = { deletingAll = false },
            )
        }
        if (removing && series != null) {
            ConfirmDialog(
                stringResource(R.string.quitar_x_de_la_biblioteca, series.title), stringResource(R.string.quitar_de_la_biblioteca_detalle), stringResource(R.string.quitar),
                onConfirm = { vm.removeLocal(onBack) }, onDismiss = { removing = false },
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
        if (openOwn && series != null) OwnTrackSheet(series, state.chapters, vm, onDismiss = { openOwn = false })
        openTracker?.let { id ->
            links[id]?.let { link -> TrackSheet(link, track.available.firstOrNull { it.first == id }?.second ?: id, latestChapter, track, vm, onDismiss = { openTracker = null }) }
        }
        if (searchingTrack) {
            TrackSearchSheet(
                ui = track,
                onSearch = vm::searchTrack,
                onSelect = { searchingTrack = false; vm.link(it) },
                onDismiss = { searchingTrack = false },
            )
        }

        val listState = rememberLazyListState()
        val density = LocalDensity.current
        val nextId = state.next?.id
        // Abierto solo el tomo por el que se va al entrar, o al traer del servidor lo leído en otro sitio. Después se queda el mismo: marcar su
        // último capítulo no lo cierra de golpe.
        val openFirst = remember(state.tomes, state.refreshing) { state.next?.takeIf(VolumeCovers::isNumbered)?.let { state.tomes.byChapter[it.id]?.volume ?: TomeHeader.NONE } }
        val filtered = state.chapterPrefs.hasFilters
        /** Los que se han abierto (o cerrado) a mano. */
        var toggled by rememberSaveable(filtered) { mutableStateOf(emptyMap<Int, Boolean>()) }
        val rows = remember(state.groups, toggled, filtered, openFirst) { state.groups.rows { toggled[it.volume] ?: (filtered || it.volume == openFirst) } }
        val tomes = remember(state.groups) { state.groups.mapNotNull { it.tome } }
        // Al buscar o elegir capítulos no pintan nada: ni salen en la búsqueda ni se les puede hacer lo que a los demás.
        val leftovers = if (selecting || state.chapterQuery.isNotBlank()) emptyList() else state.leftovers
        val started = state.chapters.any { it.isRead || it.lastPageRead > 0 || it.fractionRead() > 0f }
        val offer = remember(series, state.chapters, links) { series?.let { ReadOffer.of(it, state.chapters, started, links.values.toList()) } }
        // El botón, el que flota al bajar y «Escuchar» abren siempre lo mismo.
        val read = { speak: Boolean -> offer?.let { (if (it.again) onReadAgain else onRead)(it.chapter.id, speak) }; Unit }
        val pastHeader by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
        val headerScrolled by remember {
            derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 200 }
        }
        Scaffold(
            topBar = {
                if (selecting) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        navigationIcon = {
                            IconButton(onClick = { selectedChapterIds = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.cancelar_seleccion)) }
                        },
                        title = { Text("${selectedChapterIds.size}") },
                        actions = {
                            IconButton(onClick = { selectedChapterIds = state.shown.map { it.id }.toSet() }) {
                                Icon(Icons.Default.SelectAll, stringResource(R.string.seleccionar_todo))
                            }
                            IconButton(onClick = {
                                val shownIds = state.shown.map { it.id }.toSet()
                                selectedChapterIds = shownIds - selectedChapterIds
                            }) { Icon(Icons.Default.FlipToBack, stringResource(R.string.invertir_seleccion)) }
                            state.chapters.singleOrNull { it.id in selectedChapterIds }?.let { only ->
                                Box {
                                    var more by remember { mutableStateOf(false) }
                                    IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.mas_opciones)) }
                                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.marcar_anteriores_como_leidos)) },
                                            onClick = { more = false; vm.markPreviousRead(only); selectedChapterIds = emptySet() },
                                        )
                                    }
                                }
                            } ?: IconButton(onClick = {
                                val idxs = state.shown.mapIndexedNotNull { i, c -> if (c.id in selectedChapterIds) i else null }
                                if (idxs.size >= 2) {
                                    selectedChapterIds = state.shown.subList(idxs.first(), idxs.last() + 1).map { it.id }.toSet()
                                }
                            }) { Icon(Icons.Default.UnfoldMore, stringResource(R.string.seleccionar_rango)) }
                        },
                    )
                } else {
                    // Transparente sobre la portada difuminada; opaca en cuanto se desplaza la lista.
                    val barColor by animateColorAsState(
                        if (headerScrolled) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
                        label = "barra",
                    )
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor),
                        title = {
                            if (searchingChapters) {
                                val keyboard = LocalSoftwareKeyboardController.current
                                var typed by remember { mutableStateOf(state.chapterQuery) } // al momento, sin esperar a que vuelva del modelo
                                TextField(
                                    value = typed,
                                    onValueChange = { typed = it; vm.setChapterQuery(it) },
                                    placeholder = { Text(stringResource(R.string.buscar_capitulo), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                                    colors = TextFieldDefaults.colors(
                                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                    ),
                                    modifier = Modifier.fillMaxWidth().focusOnShow(state.chapterQuery.isEmpty()),
                                )
                            } else {
                                // Arriba del todo ya está en grande en la cabecera.
                                AnimatedVisibility(headerScrolled, enter = fadeIn(), exit = fadeOut()) {
                                    Text(series?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { if (searchingChapters) { searchingChapters = false; vm.setChapterQuery("") } else onBack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras))
                            }
                        },
                        actions = {
                            // Buscando, todo el ancho es para el campo: con los demás botones no cabría lo que se escribe.
                            if (searchingChapters) {
                                IconButton(onClick = { searchingChapters = false; vm.setChapterQuery("") }) { Icon(Icons.Default.Close, stringResource(R.string.dejar_de_buscar)) }
                                return@TopAppBar
                            }
                            IconButton(onClick = { searchingChapters = true }) { Icon(Icons.Default.Search, stringResource(R.string.buscar_capitulos)) }
                            IconButton(onClick = { filteringChapters = true }) {
                                BadgedBox(badge = { if (state.chapterPrefs.hasFilters) Badge() }) {
                                    Icon(Icons.Default.FilterList, stringResource(R.string.filtrar_y_ordenar_capitulos))
                                }
                            }
                            var downloadMenu by remember { mutableStateOf(false) }
                            if (series?.sourceId == LocalLibrary.SOURCE_ID) {
                                Box {
                                    IconButton(onClick = { downloadMenu = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.quitar_de_la_biblioteca)) }
                                    DropdownMenu(expanded = downloadMenu, onDismissRequest = { downloadMenu = false }) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.quitar_de_la_biblioteca_y_borrar)) },
                                            onClick = { downloadMenu = false; removing = true },
                                        )
                                    }
                                }
                            } else {
                                Box {
                                    IconButton(onClick = { downloadMenu = true }) { Icon(Icons.Outlined.Download, stringResource(R.string.descargas)) }
                                    DropdownMenu(expanded = downloadMenu, onDismissRequest = { downloadMenu = false }) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.descargar_no_leidos)) }, onClick = { downloadMenu = false; vm.downloadUnread() })
                                        DropdownMenuItem(text = { Text(stringResource(R.string.descargar_todo)) }, onClick = { downloadMenu = false; vm.downloadAll() })
                                        DropdownMenuItem(text = { Text(stringResource(R.string.borrar_descargas_de_esta_serie)) }, onClick = { downloadMenu = false; deletingAll = true })
                                    }
                                }
                            }
                            Box {
                                var more by remember { mutableStateOf(false) }
                                IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.mas_opciones)) }
                                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.estado_y_categorias)) }, onClick = { more = false; organizing = true })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.notas_de_la_serie)) }, onClick = { more = false; editingNotes = true })
                                    if (series?.sourceId == LocalLibrary.SOURCE_ID) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.editar_metadatos)) }, onClick = { more = false; editingMeta = true })
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(R.string.invertir_orden)) }, onClick = { more = false; vm.toggleOrder() })
                                    if (series?.customCover != null) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.restablecer_portada)) }, onClick = { more = false; vm.resetCover() })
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
                    SelectionBar {
                        IconButton(onClick = { vm.setBookmarkBatch(selectedList, selectedList.any { !it.bookmarked }); selectedChapterIds = emptySet() }) {
                            Icon(Icons.Default.Bookmark, stringResource(R.string.marcador))
                        }
                        IconButton(onClick = { vm.setReadBatch(selectedList, true); selectedChapterIds = emptySet() }) {
                            Icon(Icons.Default.DoneAll, stringResource(R.string.marcar_leidos))
                        }
                        IconButton(onClick = { vm.setReadBatch(selectedList, false); selectedChapterIds = emptySet() }) {
                            Icon(Icons.Outlined.CheckCircle, stringResource(R.string.marcar_no_leidos))
                        }
                        if (series?.sourceId != LocalLibrary.SOURCE_ID) {
                            IconButton(onClick = { vm.downloadChapters(selectedList); selectedChapterIds = emptySet() }) {
                                Icon(Icons.Outlined.Download, stringResource(R.string.descargar))
                            }
                            IconButton(onClick = { vm.deleteDownloads(selectedList); selectedChapterIds = emptySet() }) {
                                Icon(Icons.Outlined.Delete, stringResource(R.string.borrar_descargas))
                            }
                        }
                    }
                }
            },
            floatingActionButton = {
                AnimatedVisibility(!selecting && pastHeader && offer != null, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                    if (offer != null) ExtendedFloatingActionButton(
                        onClick = { read(false) },
                        icon = { Icon(offer.icon, null) },
                        text = { Text(offer.label(short = true), maxLines = 1) },
                    )
                }
            },
        ) { padding ->
            // Al abrirla se actualiza sola; la ruedecita sale solo si se ha pedido o si aún no hay capítulos.
            // Lo que se busca sale al final de la lista: sin bajar hasta ahí parecería que no pasa nada.
            val chaptersTop = with(density) { (padding.calculateTopPadding() + CHAPTERS_HEADER).roundToPx() }
            LaunchedEffect(state.chapterQuery) { if (state.chapterQuery.isNotBlank()) listState.scrollToItem(FIRST_CHAPTER, -chaptersTop) }
            var pulled by remember { mutableStateOf(false) }
            LaunchedEffect(state.refreshing) { if (!state.refreshing) pulled = false }
            PullToRefreshBox(
                isRefreshing = state.refreshing && (pulled || series != null && state.chapters.isEmpty()),
                onRefresh = { pulled = true; vm.refresh() },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(Modifier.fillMaxSize().imePadding(), state = listState) {
                    // Cabecera estilo Mihon con fondo difuminado de portada
                    item {
                        SeriesHero(
                            seriesId = seriesId,
                            series = series,
                            tags = listOfNotNull(series?.status?.label()?.takeIf { it.isNotBlank() }, series?.sourceId?.let(::sourceLabel), stringResource(R.string.mas_18).takeIf { series?.isAdult == true }),
                            readCount = state.readCount,
                            total = state.chapters.size,
                            offer = offer.takeUnless { selecting },
                            topPadding = padding.calculateTopPadding(),
                            onRead = { read(false) },
                        ) {
                            // Fila de 4 acciones rápidas (estilo Mihon + TTS directo para EPUB)
                            if (series != null) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                ) {
                                    ActionButton(
                                        icon = if (series.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        label = if (series.favorite) stringResource(R.string.favorito) else stringResource(R.string.anadir),
                                        active = series.favorite,
                                        onClick = { vm.setFavorite(!series.favorite) },
                                    )
                                    ActionButton(
                                        icon = Icons.Outlined.Category,
                                        label = if (selectedCategories.isNotEmpty()) stringResource(R.string.categ_2, selectedCategories.size) else stringResource(R.string.estado),
                                        active = selectedCategories.isNotEmpty() || series.readingStatus != null,
                                        onClick = { organizing = true },
                                    )
                                    if (series.kind == MediaKind.LIGHT_NOVEL && offer?.chapter?.format == ChapterFormat.EPUB) {
                                        ActionButton(
                                            icon = Icons.Default.Headphones,
                                            label = stringResource(R.string.escuchar),
                                            active = false,
                                            onClick = { read(true) },
                                        )
                                    } else {
                                        ActionButton(
                                            icon = Icons.Outlined.Sync,
                                            label = (links.values.map { it.score } + series.score).max().takeIf { it > 0 }?.let { "★ $it" } ?: stringResource(R.string.seguir),
                                            active = links.isNotEmpty() || series.score > 0,
                                            onClick = {
                                                val linked = links.keys.firstOrNull()
                                                if (linked != null) {
                                                    vm.selectTracker(linked)
                                                    openTracker = linked
                                                } else if (track.loggedIn) {
                                                    vm.openTrackSearch()
                                                    searchingTrack = true
                                                } else {
                                                    openOwn = true // sin cuentas se lleva en la propia app
                                                }
                                            },
                                        )
                                    }
                                    ActionButton(
                                        icon = if (series.sourceId == LocalLibrary.SOURCE_ID) Icons.Default.Edit else Icons.Outlined.EditNote,
                                        label = if (series.sourceId == LocalLibrary.SOURCE_ID) stringResource(R.string.editar) else stringResource(R.string.notas),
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

                    item {
                        // Sinopsis con degradado y botón expandir/contraer
                        series?.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                            var expanded by remember { mutableStateOf(false) }
                            var cut by remember(summary) { mutableStateOf(false) }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = cut) { expanded = !expanded }
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                    .animateContentSize(),
                            ) {
                                Box {
                                    Text(
                                        summary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { if (!expanded) cut = it.hasVisualOverflow },
                                    )
                                    if (cut && !expanded) {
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
                                if (cut) {
                                    Icon(
                                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (expanded) stringResource(R.string.contraer) else stringResource(R.string.expandir),
                                        modifier = Modifier.align(Alignment.CenterHorizontally).size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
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
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(20.dp),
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
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }

                        state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.error) }
                        if (series != null) TrackSection(
                            series = series,
                            chapters = state.chapters,
                            started = started,
                            onOpenOwn = { openOwn = true },
                            links = links,
                            latestChapter = latestChapter,
                            ui = track,
                            onOpen = { vm.selectTracker(it); openTracker = it },
                            onLink = { vm.selectTracker(it); vm.openTrackSearch(); searchingTrack = true },
                            vm = vm,
                        )

                        // Hasta que llegan los datos no hay nada que contar.
                        if (series != null) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val volumes = series.kind == MediaKind.LIGHT_NOVEL && state.shown.all { it.format == ChapterFormat.EPUB } || TrackProgress.byVolumes(state.shown)
                                val inTomes = if (tomes.isEmpty()) 0 else remember(state.shown, state.tomes) { state.tomes.count(state.shown) }
                                Text(
                                    pluralStringResource(if (volumes) R.plurals.volumenes else R.plurals.capitulos, state.shown.size, state.shown.size) +
                                        if (inTomes > 0) " · " + pluralStringResource(R.plurals.tomos, inTomes, inTomes) else "",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (tomes.isNotEmpty()) {
                                    val allOpen = rows.all { it.open }
                                    IconButton(onClick = { toggled = tomes.associate { it.volume to !allOpen } }, modifier = Modifier.size(32.dp)) {
                                        Icon(
                                            if (allOpen) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                                            stringResource(if (allOpen) R.string.contraer_todo else R.string.expandir_todo),
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                IconButton(onClick = vm::toggleOrder, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.SwapVert, stringResource(R.string.invertir_orden), modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }

                    itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, row -> row.chapter == null }) { i, row ->
                        val tome = row.group.tome
                        // Al abrir o cerrar un tomo, los demás se apartan. Cada bloque, con su hueco.
                        val place = (if (tome == null) Modifier else Modifier.animateItem()).padding(top = if (i > 0 && row.index == 0) 8.dp else 0.dp).groupedRow(row.index, row.count)
                        val ch = row.chapter
                        if (ch == null) {
                            if (tome == null) return@itemsIndexed
                            val ids = row.group.chapters.map { it.id }
                            val isSelected = selectedChapterIds.containsAll(ids)
                            val toggleSelect = { selectedChapterIds = if (isSelected) selectedChapterIds - ids.toSet() else selectedChapterIds + ids }
                            val toggle = { toggled = toggled + (tome.volume to !row.open) }
                            TomeRow(
                                modifier = place,
                                tome = tome,
                                withCover = tomes.any { it.cover != null },
                                isNext = started && nextId in ids,
                                open = row.open,
                                selected = isSelected,
                                onClick = { if (selecting) toggleSelect() else toggle() },
                                onLongClick = toggleSelect,
                                onToggle = toggle,
                            )
                            return@itemsIndexed
                        }
                        val isSelected = ch.id in selectedChapterIds
                        val toggleSelect = {
                            selectedChapterIds = if (isSelected) selectedChapterIds - ch.id else selectedChapterIds + ch.id
                        }
                        ChapterRow(
                            modifier = place,
                            chapter = ch,
                            inTome = tome != null && tome.volume != TomeHeader.NONE,
                            isNext = started && ch.id == nextId,
                            display = state.chapterPrefs.display,
                            download = state.downloads[ch.id],
                            selected = isSelected,
                            swipeStart = if (selecting) SwipeAction.OFF else state.appPrefs.chapterSwipeStart,
                            swipeEnd = if (selecting) SwipeAction.OFF else state.appPrefs.chapterSwipeEnd,
                            onOpen = { if (selecting) toggleSelect() else onRead(ch.id, false) },
                            onLongClick = toggleSelect,
                            onToggleRead = { vm.toggleRead(ch) },
                            onToggleBookmark = { vm.toggleBookmark(ch) },
                            onDownload = { vm.download(ch) },
                            onCancelDownload = { vm.cancelDownload(ch) },
                            onDeleteDownload = { vm.deleteDownload(ch) },
                        )
                    }
                    if (leftovers.isNotEmpty()) {
                        item {
                            Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 16.dp, top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.ya_no_estan_en_el_servidor),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                // Los que solo siguen por sus citas no ocupan nada, y borrarlos sería perderlas.
                                if (leftovers.any { it.downloadedPath != null }) TextButton(onClick = { deletingLeftovers = true }) { Text(stringResource(R.string.borrar)) }
                            }
                        }
                        itemsIndexed(leftovers, key = { _, ch -> ch.id }) { i, ch ->
                            ChapterRow(
                                modifier = Modifier.groupedRow(i, leftovers.size),
                                chapter = ch,
                                isNext = false,
                                display = state.chapterPrefs.display,
                                download = null,
                                selected = false,
                                swipeStart = SwipeAction.OFF,
                                swipeEnd = SwipeAction.OFF,
                                onOpen = { onRead(ch.id, false) },
                                onLongClick = {},
                                onToggleRead = { vm.toggleRead(ch) },
                                onToggleBookmark = {},
                                onDownload = {},
                                onCancelDownload = {},
                                onDeleteDownload = { vm.deleteDownload(ch) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(padding.calculateBottomPadding() + 88.dp)) }
                }
                // Los capítulos van al final de la lista, antes de los que ya no están en el servidor y del último hueco.
                val after = if (leftovers.isEmpty()) 1 else leftovers.size + 2
                val resources = LocalResources.current
                FastScroller(
                    list = remember(listState) { listState.position() },
                    label = { i ->
                        val row = rows.getOrNull((i - (listState.layoutInfo.totalItemsCount - rows.size - after)).coerceIn(0, maxOf(rows.lastIndex, 0)))
                        row?.chapter?.label(resources, byNumber = state.chapterPrefs.display == ChapterDisplay.NUMBER) ?: row?.group?.tome?.let { tomeName(it.volume, resources) }
                    },
                    modifier = Modifier.padding(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
                )
                // La lista pasa por debajo de los botones de navegación: que no se pisen.
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(padding.calculateBottomPadding()).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)))
            }
        }
    }
}

/** Puesto del primer capítulo en la lista: delante van la cabecera y la información. */
private const val FIRST_CHAPTER = 2

/** Lo que ocupa «N capítulos», que se queda a la vista al buscar. */
private val CHAPTERS_HEADER = 52.dp
