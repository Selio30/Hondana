package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.network.normalizeBaseUrl
import dev.hondana.source.api.MediaSource
import dev.hondana.source.kavita.KavitaConfig
import dev.hondana.source.kavita.KavitaSource
import dev.hondana.source.suwayomi.SuwayomiAuth
import dev.hondana.source.suwayomi.SuwayomiConfig
import dev.hondana.source.suwayomi.SuwayomiSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Construye las fuentes activas a partir de los ajustes y las mantiene actualizadas. */
class SourceManager(settings: SettingsRepository, private val http: OkHttpClient) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private data class Entry(val source: MediaSource, val baseUrl: String)

    /** null hasta que se leen los ajustes por primera vez. */
    private val entries: StateFlow<List<Entry>?> = settings.servers
        .map { s ->
            buildList {
                if (s.kavitaUrl.isNotBlank() && s.kavitaApiKey.isNotBlank()) {
                    add(Entry(KavitaSource(KavitaConfig(KAVITA_ID, "Kavita", s.kavitaUrl, s.kavitaApiKey), http), normalizeBaseUrl(s.kavitaUrl)))
                }
                if (s.suwayomiUrl.isNotBlank()) {
                    add(
                        Entry(
                            SuwayomiSource(SuwayomiConfig(
                                SUWAYOMI_ID, "Suwayomi", s.suwayomiUrl, s.suwayomiUser, s.suwayomiPassword,
                                auth = if (s.suwayomiUser.isBlank()) SuwayomiAuth.NONE
                                else runCatchingCancellable { SuwayomiAuth.valueOf(s.suwayomiAuth) }.getOrDefault(SuwayomiAuth.LOGIN),
                            ), http),
                            normalizeBaseUrl(s.suwayomiUrl),
                        ),
                    )
                }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, null)

    val sources: StateFlow<List<MediaSource>> = entries
        .map { list -> list.orEmpty().map { it.source } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Fuentes activas, esperando a que se carguen los ajustes (útil en workers en segundo plano). */
    suspend fun awaitSources(): List<MediaSource> = entries.filterNotNull().first().map { it.source }

    fun get(id: String): MediaSource? = entries.value?.firstOrNull { it.source.id == id }?.source

    suspend fun await(id: String): MediaSource? = awaitSources().firstOrNull { it.id == id }

    /**
     * Añade a la petición de una imagen las credenciales del servidor al que pertenezca.
     * Bloquea hasta que se leen los ajustes (el widget pide portadas nada más arrancar el proceso):
     * llamar solo desde los hilos de OkHttp.
     */
    fun authorizeImage(request: Request): Request {
        val url = request.url.toString()
        val active = entries.value ?: runBlocking { withTimeoutOrNull(SETTINGS_TIMEOUT_MS) { entries.filterNotNull().first() } }
        val source = active?.firstOrNull { url.startsWith(it.baseUrl) }?.source ?: return request
        return request.newBuilder()
            .url(source.authorizeImageUrl(url))
            .apply { source.imageHeaders().forEach { (k, v) -> header(k, v) } }
            .build()
    }

    companion object {
        const val KAVITA_ID = "kavita"
        const val SUWAYOMI_ID = "suwayomi"
        private const val SETTINGS_TIMEOUT_MS = 3_000L
    }
}

/** Nombre de un servidor para enseñarlo. */
fun sourceLabel(sourceId: String): String = when (sourceId) {
    LocalLibrary.SOURCE_ID -> "Local"
    "kavita" -> "Kavita"
    "suwayomi" -> "Suwayomi"
    else -> sourceId.replaceFirstChar { it.uppercase() }
}
