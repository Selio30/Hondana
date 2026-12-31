package dev.hondana.app.data

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Avisos breves de lo que sigue en marcha aunque se cambie de pantalla (importar, borrar, descargar…). Los enseña la actividad: si no está a la
 * vista, esperan a que vuelva.
 */
class AppMessages {
    private val waiting = Channel<String>(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val messages: Flow<String> = waiting.receiveAsFlow()

    fun show(message: String) {
        waiting.trySend(message)
    }
}
