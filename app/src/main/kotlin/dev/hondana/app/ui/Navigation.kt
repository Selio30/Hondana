package dev.hondana.app.ui

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.nextToRead
import dev.hondana.app.ui.downloads.DownloadsScreen
import dev.hondana.app.ui.feed.HistoryScreen
import dev.hondana.app.ui.feed.QuotesScreen
import dev.hondana.app.ui.feed.UpdatesScreen
import dev.hondana.app.ui.library.LibraryScreen
import dev.hondana.app.ui.reader.ReaderHost
import dev.hondana.app.ui.series.SeriesScreen
import dev.hondana.app.ui.settings.FolderIntro
import dev.hondana.app.ui.settings.SettingsScreen
import dev.hondana.app.ui.stats.StatsScreen
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import dev.hondana.app.ui.finder.FinderScreen
import dev.hondana.app.ui.link.LinkLibraryScreen
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import dev.hondana.app.data.AppUpdater
import dev.hondana.app.data.UpdateState
import dev.hondana.app.ui.settings.SettingsSection
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import dev.hondana.app.ui.components.CoverTransition
import dev.hondana.app.ui.components.LocalCoverTransition
import androidx.compose.animation.EnterTransition

@Serializable object LibraryRoute
@Serializable data class SettingsRoute(val section: String = "")
@Serializable object LinkLibraryRoute
@Serializable object DownloadsRoute

/** [search]: buscar [title] nada más abrir. */
@Serializable data class FinderRoute(val title: String = "", val novel: Boolean = false, val search: Boolean = true)
@Serializable object QuotesRoute
@Serializable object StatsRoute
@Serializable data class SeriesRoute(val seriesId: Long)
@Serializable data class ReaderRoute(val seriesId: Long, val chapterId: Long, val autoSpeak: Boolean = false, val annotationId: Long = 0, val direction: Int = 0)

/** Aperturas del lector pedidas desde fuera de la navegación (el widget de inicio o chips de género). */
object OpenRequests {
    /** Petición pendiente (serie, capítulo). Se guarda hasta que la navegación la atiende. */
    val reader = MutableStateFlow<Pair<Long, Long>?>(null)

    /** Pestaña de inicio pedida desde fuera (la notificación de capítulos nuevos). */
    val tab = MutableStateFlow<HomeTab?>(null)

    /** Abrir Descargas (se ha tocado su aviso). */
    val downloads = MutableStateFlow(false)

    /** Género pedido desde la ficha de serie para filtrar la biblioteca. */
    val genre = MutableStateFlow<String?>(null)

    /** Ficha de serie pedida desde fuera. */
    val series = MutableStateFlow<Long?>(null)

    /** Obra que buscar para añadirla: se ha compartido desde otra app. */
    val find = MutableStateFlow<FinderRoute?>(null)

    /**
     * Abre la serie por el capítulo que toca leer. Devuelve false si aún no se conocen sus capítulos. [catchUp] trae antes lo que se
     * haya leído en la web del servidor.
     */
    suspend fun continueSeries(db: HondanaDatabase, seriesId: Long, catchUp: suspend (seriesId: Long) -> Unit = {}): Boolean {
        catchUp(seriesId)
        val chapter = db.chapterDao().forSeries(seriesId).nextToRead() ?: return false
        reader.value = seriesId to chapter.id
        return true
    }
}

enum class HomeTab { LIBRARY, UPDATES, HISTORY, MORE }

/** Inicio: biblioteca, novedades, historial y más con barra de pestañas abajo. */
@Composable
private fun HomeScreen(
    onOpenSeries: (Long) -> Unit,
    onRead: (seriesId: Long, chapterId: Long) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdate: () -> Unit,
    onOpenQuotes: () -> Unit,
    onOpenStats: () -> Unit,
    onFind: (title: String) -> Unit,
    settings: SettingsRepository = koinInject(),
    updater: AppUpdater = koinInject(),
) {
    val update by updater.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(HomeTab.LIBRARY) }
    val appPrefs by settings.app.collectAsStateWithLifecycle(initialValue = AppPrefs())
    LaunchedEffect(Unit) {
        OpenRequests.tab.filterNotNull().collect {
            OpenRequests.tab.value = null
            tab = it
        }
    }
    BackHandler(enabled = tab != HomeTab.LIBRARY) { tab = HomeTab.LIBRARY }
    FolderIntro()
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple(HomeTab.LIBRARY, Icons.Default.CollectionsBookmark to Icons.Outlined.CollectionsBookmark, stringResource(R.string.biblioteca)),
                    Triple(HomeTab.UPDATES, Icons.Default.NewReleases to Icons.Outlined.NewReleases, stringResource(R.string.novedades)),
                    Triple(HomeTab.HISTORY, Icons.Default.WatchLater to Icons.Outlined.WatchLater, stringResource(R.string.historial)),
                    Triple(HomeTab.MORE, Icons.Default.MoreHoriz to Icons.Outlined.MoreHoriz, stringResource(R.string.mas)),
                ).forEach { (t, icons, label) ->
                    val icon = if (tab == t) icons.first else icons.second
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { BadgedBox(badge = { if (t == HomeTab.MORE && update is UpdateState.Available) Badge() }) { Icon(icon, null) } },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding)) {
            if (appPrefs.incognito) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.VisibilityOff,
                        null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.modo_incognito_activo),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            // Cada pestaña recuerda por dónde se iba al volver a ella.
            val tabs = rememberSaveableStateHolder()
            AnimatedContent(tab, Modifier.weight(1f), transitionSpec = { fadeIn(tween(NAV_MS)) togetherWith fadeOut(tween(NAV_MS / 2)) }, label = "pestaña") { current ->
                tabs.SaveableStateProvider(current) {
                    when (current) {
                        HomeTab.LIBRARY -> LibraryScreen(
                            onOpenSeries = onOpenSeries,
                            onContinue = onRead,
                            onFind = onFind,
                        )
                        HomeTab.UPDATES -> UpdatesScreen(onOpen = onRead)
                        HomeTab.HISTORY -> HistoryScreen(onOpen = onRead)
                        HomeTab.MORE -> MoreScreen(
                            onDownloads = onOpenDownloads,
                            onQuotes = onOpenQuotes,
                            onStats = onOpenStats,
                            onSettings = onOpenSettings,
                            update = (update as? UpdateState.Available)?.release?.version,
                            badKey = (update as? UpdateState.Failed)?.badKey == true,
                            onUpdate = onOpenUpdate,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Cambia de pantalla solo si esta es la que se está viendo. Mientras dura la animación, la que se va sigue recibiendo toques: dos
 * seguidos en «volver» quitarían también la de debajo y dejarían la app en blanco, y dos en una serie la abrirían dos veces.
 */
internal fun NavBackStackEntry.go(action: () -> Unit) {
    if (lifecycle.currentState == Lifecycle.State.RESUMED) action()
}

/** Lo que duran los cambios de pantalla. */
private const val NAV_MS = 250

/** Deja que las portadas de [content] viajen a otra pantalla. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.TravelingCovers(visibility: AnimatedVisibilityScope, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalCoverTransition provides remember(this, visibility) { CoverTransition(this, visibility) }, content)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun HondanaNavHost() {
    val nav = rememberNavController()
    // Peticiones que llegan de fuera: abrir Descargas (su aviso) o el lector (el widget o abrir último al iniciar).
    LaunchedEffect(nav) {
        OpenRequests.downloads.filter { it }.collect {
            OpenRequests.downloads.value = false
            nav.navigate(DownloadsRoute) { launchSingleTop = true }
        }
    }
    LaunchedEffect(nav) {
        // La pestaña la abre el inicio (ver HomeScreen): aquí se vuelve a él, que puede haber otra pantalla encima.
        OpenRequests.tab.filterNotNull().collect { nav.popBackStack<LibraryRoute>(inclusive = false) }
    }
    LaunchedEffect(nav) {
        OpenRequests.series.filterNotNull().collect { seriesId ->
            OpenRequests.series.value = null
            nav.navigate(SeriesRoute(seriesId)) { popUpTo<LibraryRoute>() }
        }
    }
    LaunchedEffect(nav) {
        OpenRequests.find.filterNotNull().collect { route ->
            OpenRequests.find.value = null
            nav.navigate(route) { popUpTo<LibraryRoute>() }
        }
    }
    LaunchedEffect(nav) {
        OpenRequests.reader.filterNotNull().collect { (seriesId, chapterId) ->
            OpenRequests.reader.value = null
            nav.navigate(ReaderRoute(seriesId, chapterId)) { popUpTo<LibraryRoute>() }
        }
    }
    SharedTransitionLayout {
        NavHost(
            navController = nav,
            startDestination = LibraryRoute,
            modifier = Modifier.background(MaterialTheme.colorScheme.background),
            enterTransition = { fadeIn(tween(NAV_MS)) + slideInHorizontally(tween(NAV_MS)) { it / 12 } },
            // La de debajo se queda quieta mientras la otra aparece o se va: si se fundieran las dos, se vería el fondo.
            exitTransition = { fadeOut(tween(1, delayMillis = NAV_MS)) },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { fadeOut(tween(NAV_MS)) + slideOutHorizontally(tween(NAV_MS)) { it / 12 } },
        ) {
            composable<LibraryRoute> { entry ->
                TravelingCovers(this) {
                    HomeScreen(
                        onOpenSeries = { entry.go { nav.navigate(SeriesRoute(it)) } },
                        onRead = { seriesId, chapterId -> entry.go { nav.navigate(ReaderRoute(seriesId, chapterId)) } },
                        onOpenDownloads = { entry.go { nav.navigate(DownloadsRoute) } },
                        onOpenSettings = { entry.go { nav.navigate(SettingsRoute()) } },
                        onOpenUpdate = { entry.go { nav.navigate(SettingsRoute(SettingsSection.ABOUT.name)) } },
                        onOpenQuotes = { entry.go { nav.navigate(QuotesRoute) } },
                        onOpenStats = { entry.go { nav.navigate(StatsRoute) } },
                        onFind = { entry.go { nav.navigate(FinderRoute(it)) } },
                    )
                }
            }
            composable<FinderRoute> { entry ->
                FinderScreen(
                    request = entry.toRoute<FinderRoute>(),
                    onBack = { entry.go { nav.popBackStack() } },
                    onOpenSettings = { entry.go { nav.navigate(SettingsRoute()) } },
                )
            }
            composable<DownloadsRoute> { entry -> DownloadsScreen(onBack = { entry.go { nav.popBackStack() } }) }
            composable<QuotesRoute> { entry ->
                QuotesScreen(onBack = { entry.go { nav.popBackStack() } }, onOpen = { seriesId, chapterId, annotationId ->
                    entry.go { nav.navigate(ReaderRoute(seriesId, chapterId, annotationId = annotationId)) }
                })
            }
            composable<StatsRoute> { entry -> StatsScreen(onBack = { entry.go { nav.popBackStack() } }) }
            composable<SettingsRoute> { entry ->
                SettingsScreen(
                    onBack = { entry.go { nav.popBackStack() } },
                    onLinkLibrary = { entry.go { nav.navigate(LinkLibraryRoute) } },
                    initialSection = entry.toRoute<SettingsRoute>().section,
                )
            }
            composable<LinkLibraryRoute> { entry -> LinkLibraryScreen(onBack = { entry.go { nav.popBackStack() } }) }
            // Sin deslizarse: lo que se mueve es la portada, de la biblioteca a su sitio en la ficha.
            composable<SeriesRoute>(enterTransition = { fadeIn(tween(NAV_MS)) }, popExitTransition = { fadeOut(tween(NAV_MS)) }) { entry ->
                val route = entry.toRoute<SeriesRoute>()
                TravelingCovers(this) {
                    SeriesScreen(
                        seriesId = route.seriesId,
                        onBack = { entry.go { nav.popBackStack() } },
                        onRead = { chapterId, autoSpeak -> entry.go { nav.navigate(ReaderRoute(route.seriesId, chapterId, autoSpeak)) } },
                        onReadAgain = { chapterId, autoSpeak -> entry.go { nav.navigate(ReaderRoute(route.seriesId, chapterId, autoSpeak, direction = 1)) } },
                        onGenreClick = { genre ->
                            OpenRequests.genre.value = genre
                            OpenRequests.tab.value = HomeTab.LIBRARY
                            nav.popBackStack<LibraryRoute>(inclusive = false)
                        },
                    )
                }
            }
            composable<ReaderRoute> { entry ->
                val route = entry.toRoute<ReaderRoute>()
                ReaderHost(
                    seriesId = route.seriesId,
                    chapterId = route.chapterId,
                    autoSpeak = route.autoSpeak,
                    annotationId = route.annotationId,
                    direction = route.direction,
                    onBack = { entry.go { nav.popBackStack() } },
                    onOpenChapter = { chapterId, direction ->
                        entry.go { nav.navigate(ReaderRoute(route.seriesId, chapterId, direction = direction)) { popUpTo<ReaderRoute> { inclusive = true } } }
                    },
                    onOpenSeries = {
                        // Si se llegó desde la ficha, se vuelve a ella; si no (Seguir leyendo, widget…), se abre.
                        val fromSeries = nav.previousBackStackEntry?.destination?.hasRoute<SeriesRoute>() == true
                        entry.go {
                            if (fromSeries) nav.popBackStack()
                            else nav.navigate(SeriesRoute(route.seriesId)) { popUpTo<ReaderRoute> { inclusive = true } }
                        }
                    },
                )
            }
        }
    }
}
