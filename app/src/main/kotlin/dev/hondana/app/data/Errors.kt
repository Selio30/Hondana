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

/** ¿El servidor está caído o reiniciándose? También si contesta por él el proxy («HTTP 502 Bad Gateway»). */
fun Throwable.isServerDown(): Boolean =
    isOffline() || generateSequence(this) { it.cause }.any { GATEWAY_ERROR.containsMatchIn(it.message.orEmpty()) }

private val GATEWAY_ERROR = Regex("\\bHTTP 50[234]\\b")

/** Mensaje legible para mostrar al usuario en lugar del texto técnico de la excepción. */
fun Throwable.userMessage(fallback: String = "Ha ocurrido un error"): String = when {
    isOffline() -> "Sin conexión con el servidor"
    isServerDown() -> "El servidor no responde: puede estar apagado o reiniciándose"
    this is IOException && message.isNullOrBlank() -> fallback
    else -> message?.takeIf { it.isNotBlank() } ?: fallback
}
