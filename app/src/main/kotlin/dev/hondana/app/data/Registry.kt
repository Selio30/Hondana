package dev.hondana.app.data

import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.RegistryQueueEntity
import dev.hondana.core.database.isDetached
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.network.normalizeBaseUrl
import dev.hondana.source.api.SourceAuthException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * El registro de lectura, un servicio opcional en tu servidor (su API, en docs/ARQUITECTURA.md §4.7): guarda en tu servidor lo que se lee en Hondana, con su historial, también de obras que no
 * están en ningún servicio de seguimiento.
 *
 * De cada serie que cambia se envía cómo está entera, no lo que ha cambiado: si algo se pierde por el camino, lo siguiente lo arregla. El
 * servidor compara con lo que tenía y apunta los avances. Lo pendiente espera en la base de datos (`registry_queue`).
 */
class Registry(private val db: HondanaDatabase, private val settings: SettingsRepository, private val http: OkHttpClient) {

    private val queue get() = db.registryQueueDao()

    /** Deja estas series para enviar. Devuelve false si no hay registro al que enviarlas. */
    suspend fun mark(seriesIds: Collection<Long>): Boolean {
        if (seriesIds.isEmpty() || !settings.hasRegistry.first()) return false
        val now = System.currentTimeMillis()
        queue.mark(seriesIds.distinct().map { RegistryQueueEntity(it, now) })
        return true
    }

    /** Al conectarlo o restaurar una copia: todo lo que tenga algo tuyo. */
    suspend fun markAll(): Boolean = mark(db.seriesDao().withProgress())

    suspend fun hasPending(): Boolean = settings.hasRegistry.first() && queue.pending().isNotEmpty()

    /** Comprueba la dirección y la clave. */
    suspend fun check(): Result<Unit> = runCatchingCancellable { call("ping", null) }

    /** Devuelve false si algo ha fallado y conviene volver a intentarlo dentro de un rato. */
    suspend fun send(): Boolean {
        if (!settings.hasRegistry.first()) return true
        for (group in queue.pending().chunked(BATCH)) {
            val series = group.mapNotNull { snapshot(it) } // las que se hayan borrado no se envían: allí se conserva lo que hubiera
            val sent = series.isEmpty() || runCatchingCancellable { call("series", JSON.encodeToString(Upload.serializer(), Upload(series)).toRequestBody(TYPE)) }
                // Si no lo entiende no lo entenderá la próxima vez: con el siguiente cambio de la serie se le vuelve a enviar.
                .fold({ true }, { it is RejectedException })
            if (!sent) return false
            group.forEach { queue.remove(it.seriesId, it.changedAtEpochMs) }
        }
        return true
    }

    private suspend fun snapshot(item: RegistryQueueEntity): SeriesState? {
        val s = db.seriesDao().get(item.seriesId) ?: return null
        val chapters = db.chapterDao().forSeries(s.id)
        if (s.isDetached || chapters.any { it.isDetached }) return null // se enviará al saber qué número tiene en el servidor de ahora
        return SeriesState(
            key = "${s.sourceId}/${s.remoteId}", title = s.title, kind = s.kind.name, source = sourceLabel(s.sourceId), publication = s.status.name, adult = s.isAdult,
            status = s.readingStatus?.name, score = s.score, startedOn = s.startedOn, finishedOn = s.finishedOn,
            total = chapters.size, changedAt = item.changedAtEpochMs,
            links = db.trackLinkDao().forSeries(s.id).associate { it.tracker to it.remoteId },
            chapters = chapters.filter { it.isRead || it.lastPageRead > 0 }.map {
                ChapterState(it.remoteId, it.title, it.number, it.volume, it.isRead, it.lastPageRead, it.pageCount, it.readAtEpochMs)
            },
        )
    }

    private suspend fun call(path: String, body: RequestBody?) = withContext(Dispatchers.IO) {
        val server = settings.current()
        // Tras recuperar los ajustes en otro móvil no se puede leer, y con cinco intentos sin ella el registro lo bloquea una hora.
        if (server.registryKey.isBlank()) throw SourceAuthException("Falta la clave del registro: vuelve a ponerla en Ajustes")
        val request = Request.Builder().url(normalizeBaseUrl(server.registryUrl) + "/api/$path")
            .header("Authorization", "Bearer ${server.registryKey}")
            .apply { if (body != null) post(body) }
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 401 || response.code == 403 -> throw SourceAuthException("La clave del registro no es válida")
                response.code == 429 -> throw IOException("El registro ha bloqueado este móvil un rato por entrar con una clave equivocada")
                response.code in REJECTED -> throw RejectedException("HTTP ${response.code}")
                !response.isSuccessful -> throw IOException("HTTP ${response.code}")
                // En esa dirección hay otra cosa: sin mirarlo se daría por enviado.
                !response.body.string().contains(SIGNATURE) -> throw IOException("En esa dirección no está el registro de Hondana")
            }
        }
    }

    private class RejectedException(message: String) : IOException(message)

    @Serializable
    internal data class Upload(val series: List<SeriesState>)

    @Serializable
    internal data class SeriesState(
        val key: String,
        val title: String,
        val kind: String,
        val source: String,
        val publication: String,
        val adult: Boolean,
        val status: String?,
        val score: Int,
        val startedOn: String?,
        val finishedOn: String?,
        /** Capítulos que hay, leídos o no. */
        val total: Int,
        val changedAt: Long,
        /** Servicio → id de la obra en él. */
        val links: Map<String, Long>,
        /** Solo los leídos o empezados. */
        val chapters: List<ChapterState>,
    )

    @Serializable
    internal data class ChapterState(val key: String, val title: String, val number: Float, val volume: Float?, val read: Boolean, val page: Int, val pages: Int?, val readAt: Long?)

    private companion object {
        const val BATCH = 10
        const val SIGNATURE = "hondana-registro"
        val REJECTED = setOf(400, 413, 422)
        val TYPE = "application/json".toMediaType()
        val JSON = Json { encodeDefaults = true }
    }
}
