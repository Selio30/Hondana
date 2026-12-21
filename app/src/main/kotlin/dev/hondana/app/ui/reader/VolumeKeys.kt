package dev.hondana.app.ui.reader

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Puente entre la Activity (que recibe las teclas) y el lector. */
object VolumeKeys {
    /** El lector lo activa mientras está visible; fuera de él las teclas de volumen funcionan normal. */
    @Volatile var enabled: Boolean = false

    private val _events = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    /** +1 = siguiente página (volumen abajo), -1 = anterior (volumen arriba). */
    val events: SharedFlow<Int> = _events

    fun emit(direction: Int): Boolean = enabled && _events.tryEmit(direction)
}
