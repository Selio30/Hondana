package dev.hondana.app.data

import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.runCatchingCancellable
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Mantiene al día las portadas. Las imágenes se guardan en el móvil y no se vuelven a pedir, y en Kavita la dirección de una portada es la
 * misma aunque cambie la imagen. Por eso se le pregunta si ha cambiado y, si es así, la fecha de la nueva se pone detrás de la dirección
 * (`…?seriesId=10#1798410264`): pasa a ser otra, y se carga de nuevo en todas partes. Lo que va detrás de «#» no se envía al servidor.
 *
 * También pide a [volumes] las portadas de los tomos que falten o que hayan salido.
 */
class CoverUpdates(
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val volumes: VolumeCatalog,
    private val http: OkHttpClient,
    private val scope: CoroutineScope,
    /** Trae la imagen y la deja guardada en el móvil. Hasta que no esté no se cambia: sin red se seguiría viendo la de antes. */
    private val load: suspend (url: String) -> Boolean,
) {
    private val checked = ConcurrentHashMap<String, Long>()
    private val working = Mutex()

    /** Lo mira sin hacer esperar a nadie: [seriesId] o, si es null, toda la biblioteca. */
    fun soon(seriesId: Long? = null) {
        scope.launch { runCatchingCancellable { update(seriesId) } }
    }

    suspend fun update(seriesId: Long? = null) = working.withLock {
        fun List<SeriesEntity>.onServer() = filter { it.sourceId != LocalLibrary.SOURCE_ID }
        suspend fun series() = (if (seriesId == null) db.seriesDao().library() else listOfNotNull(db.seriesDao().get(seriesId))).onServer()
        volumes.update(series())
        val now = System.currentTimeMillis()
        val urls = series().mapNotNull { it.volumeCover ?: it.coverUrl }.distinct().filter { now - (checked[it.plain()] ?: 0) > AGAIN_MS }
        for (group in urls.chunked(PARALLEL)) {
            val results = coroutineScope { group.map { url -> async { runCatchingCancellable { check(url) } } }.awaitAll() }
            if (results.all { it.exceptionOrNull()?.isServerDown() == true }) break
        }
    }

    private suspend fun check(url: String) {
        val new = newer(url)
        checked[url.plain()] = System.currentTimeMillis()
        if (new != null && load(new)) db.seriesDao().replaceCover(url, new)
    }

    /** La dirección de la portada que hay ahora en el servidor, o null si es la misma o no se sabe. */
    private suspend fun newer(url: String): String? = withContext(Dispatchers.IO) {
        val known = url.substringAfter('#', "").toLongOrNull()
        val headers = Headers.Builder().apply { if (known != null) set("If-Modified-Since", Date(known * 1000)) }.build()
        val plain = Request.Builder().url(url.plain()).headers(headers).build()
        val request = sources.authorizeImage(plain)
        if (request === plain) return@withContext null // no es de un servidor
        http.newCall(request).execute().use { response ->
            // 304: sigue siendo la misma. Sin fecha (Suwayomi) no se puede saber así: ya la pone él en la dirección.
            val date = response.headers.getDate("Last-Modified")?.takeIf { response.isSuccessful } ?: return@withContext null
            "${url.plain()}#${date.time / 1000}".takeIf { it != url }
        }
    }

    private fun String.plain() = substringBefore('#')

    private companion object {
        const val PARALLEL = 4
        const val AGAIN_MS = 2 * 60_000L
    }
}
