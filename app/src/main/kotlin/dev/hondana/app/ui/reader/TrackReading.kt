package dev.hondana.app.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.ReadingClock
import dev.hondana.app.data.ReadingTracker
import dev.hondana.app.data.SettingsRepository
import kotlinx.coroutines.delay
import org.koin.compose.koinInject

/**
 * Registra el tiempo de lectura de la serie para las estadísticas. [position] cambia al pasar
 * página; solo cuenta mientras el lector está en primer plano y hay actividad.
 */
@Composable
fun TrackReading(
    seriesId: Long,
    position: Any?,
    tracker: ReadingTracker = koinInject(),
    settings: SettingsRepository = koinInject(),
) {
    val appPrefs by settings.app.collectAsStateWithLifecycle(initialValue = AppPrefs())
    if (appPrefs.incognito) return
    val clock = remember(seriesId) { ReadingClock() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, seriesId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> clock.resume(System.currentTimeMillis())
                Lifecycle.Event.ON_PAUSE -> {
                    clock.pause(System.currentTimeMillis())
                    tracker.flush(seriesId, clock)
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) clock.resume(System.currentTimeMillis())
        onDispose {
            owner.lifecycle.removeObserver(observer)
            clock.pause(System.currentTimeMillis())
            tracker.flush(seriesId, clock)
        }
    }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(position) {
        // La primera posición es la de apertura, no una página leída.
        clock.activity(System.currentTimeMillis(), page = !first[0])
        first[0] = false
    }
    // Se guarda cada minuto por si la app se cierra de golpe.
    LaunchedEffect(seriesId) {
        while (true) {
            delay(60_000)
            clock.activity(System.currentTimeMillis())
            tracker.flush(seriesId, clock)
        }
    }
}
