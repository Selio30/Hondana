package dev.hondana.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.MoreHoriz
import dev.hondana.app.ui.feed.HistoryScreen
import dev.hondana.app.ui.feed.QuotesScreen
import dev.hondana.app.ui.stats.StatsScreen
import dev.hondana.app.ui.feed.UpdatesScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.hondana.app.data.nextToRead
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.hondana.app.ui.library.LibraryScreen
import dev.hondana.app.ui.reader.ReaderHost
import dev.hondana.app.ui.series.SeriesScreen
import dev.hondana.app.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable object QuotesRoute
@Serializable object StatsRoute
@Serializable data class SeriesRoute(val seriesId: Long)
@Serializable data class ReaderRoute(val seriesId: Long, val chapterId: Long)

/** Aperturas del lector pedidas desde fuera de la navegación (el widget de inicio). */
object OpenRequests {
    /** Petición pendiente (serie, capítulo). Se guarda hasta que la navegación la atiende. */
    val reader = MutableStateFlow<Pair<Long, Long>?>(null)

    /** Pestaña de inicio pedida desde fuera (la notificación de capítulos nuevos). */
    val tab = MutableStateFlow<HomeTab?>(null)

    /** Abre la serie por el capítulo que toca leer. */
    suspend fun continueSeries(db: HondanaDatabase, seriesId: Long) {
        val chapter = db.chapterDao().forSeries(seriesId).nextToRead() ?: return
        reader.value = seriesId to chapter.id
    }
}

enum class HomeTab { LIBRARY, UPDATES, HISTORY, MORE }

/** Inicio: biblioteca, novedades e historial con barra de pestañas abajo. */
@Composable
private fun HomeScreen(
    onOpenSeries: (Long) -> Unit,
    onRead: (seriesId: Long, chapterId: Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenQuotes: () -> Unit,
    onOpenStats: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(HomeTab.LIBRARY) }
    LaunchedEffect(Unit) {
        OpenRequests.tab.filterNotNull().collect {
            OpenRequests.tab.value = null
            tab = it
        }
    }
    BackHandler(enabled = tab != HomeTab.LIBRARY) { tab = HomeTab.LIBRARY }
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple(HomeTab.LIBRARY, Icons.Default.CollectionsBookmark, "Biblioteca"),
                    Triple(HomeTab.UPDATES, Icons.Default.NewReleases, "Novedades"),
                    Triple(HomeTab.HISTORY, Icons.Default.History, "Historial"),
                    Triple(HomeTab.MORE, Icons.Default.MoreHoriz, "Más"),
                ).forEach { (t, icon, label) ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(icon, null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            when (tab) {
                HomeTab.LIBRARY -> LibraryScreen(onOpenSeries = onOpenSeries, onContinue = onRead, onOpenSettings = onOpenSettings)
                HomeTab.UPDATES -> UpdatesScreen(onOpen = onRead)
                HomeTab.HISTORY -> HistoryScreen(onOpen = onRead)
                HomeTab.MORE -> MoreScreen(onQuotes = onOpenQuotes, onStats = onOpenStats, onSettings = onOpenSettings)
            }
        }
    }
}

@Composable
fun HondanaNavHost() {
    val nav = rememberNavController()
    // Peticiones de abrir el lector que llegan de fuera (el widget).
    LaunchedEffect(nav) {
        OpenRequests.reader.filterNotNull().collect { (seriesId, chapterId) ->
            OpenRequests.reader.value = null
            nav.navigate(ReaderRoute(seriesId, chapterId)) { popUpTo<LibraryRoute>() }
        }
    }
    NavHost(navController = nav, startDestination = LibraryRoute) {
        composable<LibraryRoute> {
            HomeScreen(
                onOpenSeries = { nav.navigate(SeriesRoute(it)) },
                onRead = { seriesId, chapterId -> nav.navigate(ReaderRoute(seriesId, chapterId)) },
                onOpenSettings = { nav.navigate(SettingsRoute) },
                onOpenQuotes = { nav.navigate(QuotesRoute) },
                onOpenStats = { nav.navigate(StatsRoute) },
            )
        }
        composable<QuotesRoute> {
            QuotesScreen(onBack = nav::popBackStack, onOpen = { seriesId, chapterId -> nav.navigate(ReaderRoute(seriesId, chapterId)) })
        }
        composable<StatsRoute> { StatsScreen(onBack = nav::popBackStack) }
        composable<SettingsRoute> { SettingsScreen(onBack = nav::popBackStack) }
        composable<SeriesRoute> { entry ->
            val route = entry.toRoute<SeriesRoute>()
            SeriesScreen(
                seriesId = route.seriesId,
                onBack = nav::popBackStack,
                onRead = { chapterId -> nav.navigate(ReaderRoute(route.seriesId, chapterId)) },
            )
        }
        composable<ReaderRoute> { entry ->
            val route = entry.toRoute<ReaderRoute>()
            ReaderHost(
                seriesId = route.seriesId,
                chapterId = route.chapterId,
                onBack = nav::popBackStack,
                onOpenChapter = { chapterId ->
                    nav.navigate(ReaderRoute(route.seriesId, chapterId)) {
                        popUpTo<ReaderRoute> { inclusive = true }
                    }
                },
            )
        }
    }
}
