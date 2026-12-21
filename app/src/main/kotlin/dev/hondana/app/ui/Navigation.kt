package dev.hondana.app.ui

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
@Serializable data class SeriesRoute(val seriesId: Long)
@Serializable data class ReaderRoute(val seriesId: Long, val chapterId: Long)

/** Aperturas del lector pedidas desde fuera de la navegación (el widget de inicio). */
object OpenRequests {
    /** Petición pendiente (serie, capítulo). Se guarda hasta que la navegación la atiende. */
    val reader = MutableStateFlow<Pair<Long, Long>?>(null)

    /** Abre la serie por el capítulo que toca leer. */
    suspend fun continueSeries(db: HondanaDatabase, seriesId: Long) {
        val chapter = db.chapterDao().forSeries(seriesId).nextToRead() ?: return
        reader.value = seriesId to chapter.id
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
            LibraryScreen(
                onOpenSeries = { nav.navigate(SeriesRoute(it)) },
                onContinue = { seriesId, chapterId -> nav.navigate(ReaderRoute(seriesId, chapterId)) },
                onOpenSettings = { nav.navigate(SettingsRoute) },
            )
        }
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
