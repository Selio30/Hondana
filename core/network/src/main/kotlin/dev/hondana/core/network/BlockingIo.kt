package dev.hondana.core.network

import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Para los interceptores de OkHttp, que son bloqueantes: ejecuta [block] y espera a que acabe. Cualquier fallo sale como
 * [IOException]: con otra excepción, OkHttp no solo da la petición por fallida, la deja escapar en su hilo y eso cierra la app.
 */
fun <T> blockingIo(block: suspend () -> T): T = try {
    runBlocking { block() }
} catch (e: IOException) {
    throw e
} catch (e: Exception) {
    throw IOException(e.message, e)
}
