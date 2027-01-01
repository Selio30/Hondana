package dev.hondana.app.data

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.serialization.SerializationException

/** ¿El fallo se debe a que no hay red o el servidor no responde? */
fun Throwable.isOffline(): Boolean = generateSequence(this) { it.cause }.any {
    it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException
}

/** El servidor es otro, o se ha instalado de cero: los números que se sabían son ahora de otras series. Se arregla al actualizar la biblioteca. */
class OtherServerException : IOException("El servidor ha cambiado: actualiza la biblioteca")

/** ¿El servidor está caído o reiniciándose? También si contesta por él el proxy («HTTP 502 Bad Gateway») o si corta la conexión sin contestar. */
fun Throwable.isServerDown(): Boolean =
    isOffline() || generateSequence(this) { it.cause }.any { NO_ANSWER.containsMatchIn(it.message.orEmpty()) }

/** Lo segundo es de OkHttp. Un EOFException a secas no vale: también lo da un archivo a medias. */
private val NO_ANSWER = Regex("\\bHTTP 50[234]\\b|unexpected end of stream on ")

/** Mensaje legible para mostrar al usuario en lugar del texto técnico de la excepción. */
fun Throwable.userMessage(fallback: String = "Ha ocurrido un error"): String = when {
    isOffline() -> "Sin conexión con el servidor"
    isServerDown() -> "El servidor no responde: puede estar apagado o reiniciándose"
    // Se esperaban datos y ha llegado otra cosa: una página de acceso del proxy, otro programa en esa dirección…
    generateSequence(this) { it.cause }.any { it is SerializationException } -> "El servidor ha contestado algo que no se entiende: revisa su dirección"
    this is IOException && message.isNullOrBlank() -> fallback
    else -> message?.takeIf { it.isNotBlank() } ?: fallback
}
