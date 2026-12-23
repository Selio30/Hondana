package dev.hondana.app.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Avisos breves de lo que sigue en marcha aunque se cambie de pantalla (importar, borrar, descargar…). Los enseña la actividad. */
class AppMessages {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    fun show(message: String) {
        _messages.tryEmit(message)
    }
}
