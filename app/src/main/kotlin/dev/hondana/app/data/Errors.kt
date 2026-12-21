package dev.hondana.app.data

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** ¿El fallo se debe a que no hay red o el servidor no responde? */
fun Throwable.isOffline(): Boolean = generateSequence(this) { it.cause }.any {
    it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException
}

/** Mensaje legible para mostrar al usuario en lugar del texto técnico de la excepción. */
fun Throwable.userMessage(fallback: String = "Ha ocurrido un error"): String = when {
    isOffline() -> "Sin conexión con el servidor"
    this is IOException && message.isNullOrBlank() -> fallback
    else -> message?.takeIf { it.isNotBlank() } ?: fallback
}
