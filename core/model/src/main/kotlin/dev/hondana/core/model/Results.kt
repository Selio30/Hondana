package dev.hondana.core.model

import kotlin.coroutines.cancellation.CancellationException

/**
 * Como [runCatching], pero deja pasar [CancellationException]: si la corrutina se cancela
 * (el usuario cancela, WorkManager para el trabajo, se cierra la pantalla) la cancelación
 * sigue su curso en vez de convertirse en un error que se reintenta o se muestra.
 * Es `inline`, así que el bloque puede llamar a funciones `suspend`.
 */
inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }
