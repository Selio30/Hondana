package dev.hondana.app.data

import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.isDetached
import dev.hondana.core.model.Series
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.network.isValidBaseUrl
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Construye las fuentes activas a partir de los ajustes y las mantiene actualizadas. */
class SourceManager(settings: SettingsRepository, private val http: OkHttpClient) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Entry(val source: MediaSource, baseUrl: String) {
        /** Cuándo se vio por última vez que sigue siendo el mismo servidor. */
        @Volatile var sameAt = 0L

        private val base = baseUrl.toHttpUrl()
        val path = base.encodedPath.trimEnd('/') + "/"

        /** No basta con que empiece igual: «https://casa.com» también es el principio de «https://casa.com:8443» y de «https://casa.com.otro.sitio». */
        fun owns(url: HttpUrl) = url.scheme == base.scheme && url.host == base.host && url.port == base.port && url.encodedPath.startsWith(path)
    }

    private class Active(val servers: ServerSettings, val entries: List<Entry>)

    /** null hasta que se leen los ajustes por primera vez. */
    private val active: StateFlow<Active?> = settings.servers
        .map { Active(it, build(it)) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private fun build(s: ServerSettings): List<Entry> = listOfNotNull(
        if (!s.hasKavita) null
        else entry(s.kavitaUrl) { KavitaSource(KavitaConfig(KAVITA_ID, "Kavita", it, s.kavitaApiKey), http) },
        if (s.suwayomiUrl.isBlank()) null
        else entry(s.suwayomiUrl) {
            val auth = if (s.suwayomiUser.isBlank()) SuwayomiAuth.NONE
            else runCatchingCancellable { SuwayomiAuth.valueOf(s.suwayomiAuth) }.getOrDefault(SuwayomiAuth.LOGIN)
            SuwayomiSource(SuwayomiConfig(SUWAYOMI_ID, "Suwayomi", it, s.suwayomiUser, s.suwayomiPassword, auth), http)
        },
    )

    /** Una dirección mal escrita no da servidor, pero tampoco puede tirar la app: lo haría cada vez que se abriera. */
    private fun entry(url: String, create: (baseUrl: String) -> MediaSource): Entry? =
        if (isValidBaseUrl(url)) normalizeBaseUrl(url).let { Entry(create(it), it) } else null

    /** Fuentes activas. Cambian al cambiar los servidores en Ajustes. */
    val sources: Flow<List<MediaSource>> = active.filterNotNull().map { a -> a.entries.map { it.source } }

    /** Fuentes activas, esperando a que se carguen los ajustes (útil en workers en segundo plano). */
    suspend fun awaitSources(): List<MediaSource> = sources.first()

    /** Las hechas con [servers], que se acaban de guardar: justo después [awaitSources] aún puede dar las de antes. */
    suspend fun sourcesFor(servers: ServerSettings): List<MediaSource> =
        active.filterNotNull().first { it.servers == servers }.entries.map { it.source }

    suspend fun await(id: String): MediaSource? = awaitSources().firstOrNull { it.id == id }

    private suspend fun entryOf(id: String): Entry? = active.filterNotNull().first().entries.firstOrNull { it.source.id == id }

    /** La ficha de una serie en su servidor. Si su número es ahora de otra, [OtherServerException]. */
    suspend fun detail(series: SeriesEntity): Series {
        val entry = entryOf(series.sourceId) ?: error("Fuente ${series.sourceId} no configurada")
        if (series.isDetached) throw OtherServerException()
        val detail = entry.source.getSeriesDetail(series.key)
        if (detail.identity != null && series.identity != null && detail.identity != series.identity) throw OtherServerException()
        entry.sameAt = System.currentTimeMillis()
        return detail
    }

    /**
     * Como [await], pero asegurándose de que es el servidor de siempre: en otro, o en uno instalado de cero, lo leído se apuntaría en otra serie y se
     * descargaría lo que no es. Se mira con [series], y solo de vez en cuando.
     */
    suspend fun awaitSame(series: SeriesEntity): MediaSource? {
        val entry = entryOf(series.sourceId) ?: return null
        if (series.identity != null && System.currentTimeMillis() - entry.sameAt > SAME_MS) detail(series)
        return entry.source
    }

    /**
     * Añade a la petición de una imagen las credenciales del servidor al que pertenezca.
     * Bloquea hasta que se leen los ajustes (el widget pide portadas nada más arrancar el proceso):
     * llamar solo desde los hilos de OkHttp.
     */
    fun authorizeImage(request: Request): Request {
        val url = request.url.toString()
        val active = active.value ?: runBlocking { withTimeoutOrNull(SETTINGS_TIMEOUT_MS) { active.filterNotNull().first() } }
        // Si uno cuelga del otro (casa.com y casa.com/suwayomi), el más concreto.
        val source = active?.entries?.filter { it.owns(request.url) }?.maxByOrNull { it.path.length }?.source ?: return request
        return request.newBuilder()
            .url(source.authorizeImageUrl(url))
            .apply { source.imageHeaders().forEach { (k, v) -> header(k, v) } }
            .build()
    }

    companion object {
        const val KAVITA_ID = "kavita"
        const val SUWAYOMI_ID = "suwayomi"
        private const val SETTINGS_TIMEOUT_MS = 3_000L
        private const val SAME_MS = 10 * 60_000L
    }
}

/** Nombre de un servidor para enseñarlo. */
fun sourceLabel(sourceId: String): String = when (sourceId) {
    LocalLibrary.SOURCE_ID -> "Local"
    "kavita" -> "Kavita"
    "suwayomi" -> "Suwayomi"
    else -> sourceId.replaceFirstChar { it.uppercase() }
}
