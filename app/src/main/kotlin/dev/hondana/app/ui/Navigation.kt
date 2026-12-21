package dev.hondana.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.hondana.app.ui.library.LibraryScreen
import dev.hondana.app.ui.reader.ReaderScreen
import dev.hondana.app.ui.series.SeriesScreen
import dev.hondana.app.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable data class SeriesRoute(val seriesId: Long)
@Serializable data class ReaderRoute(val seriesId: Long, val chapterId: Long)

@Composable
fun HondanaNavHost() {
    val nav = rememberNavController()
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
            ReaderScreen(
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
