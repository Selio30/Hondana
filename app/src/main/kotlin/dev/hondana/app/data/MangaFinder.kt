package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.network.normalizeBaseUrl
import dev.hondana.source.api.SourceAuthException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException

/**
 * Una obra según los catálogos (AniList, MangaUpdates): aquí se elige qué leer, y de qué fuentes sale lo decide el servidor.
 * Los nombres son los que él usa.
 */
@Serializable
data class FinderWork(
    val id: String,
    @SerialName("titulo") val title: String,
    /** Otro de sus títulos: el que se ha buscado o, si es el principal, el inglés. */
    @SerialName("otro") val otherTitle: String = "",
    /** Manga, manhwa, manhua… */
    @SerialName("tipo") val type: String = "",
    @SerialName("año") val year: Int? = null,
    @SerialName("autor") val author: String = "",
    /** «terminada», «en curso», «en pausa»… */
    @SerialName("estado") val status: String = "",
    /** Los que tiene o, si sigue saliendo, por el que va. */
    @SerialName("capitulos") val chapters: Int? = null,
    @SerialName("adultos") val adult: Boolean = false,
    /** Cómo se llama en la biblioteca del servidor, si ya está: elegirla la completa, sin duplicarla. */
    @SerialName("tienes") val ownedAs: String = "",
    @Transient val cover: String? = null,
) {
    val finished get() = status == "terminada"
    val owned get() = ownedAs.isNotEmpty()
}

/** Una obra tal como está en una de las fuentes, para las que no salen en los catálogos. */
data class FinderCandidate(
    val id: Long,
    val title: String,
    val source: String,
    /** La fuente está en español de España; si no, es latinoamericana. */
    val fromSpain: Boolean,
    val chapters: Int,
    val cover: String?,
    /** Ya está en la biblioteca del servidor: elegirla le añade una fuente más, sin duplicarla. */
    val owned: Boolean,
)

sealed interface FinderSearch {
    val title: String?

    data object None : FinderSearch {
        override val title = null
    }

    /** [works]: pregunta a los catálogos, que es cosa de segundos; si no, a las fuentes. */
    data class Running(override val title: String, val seconds: Int, val step: String, val works: Boolean = false) : FinderSearch

    /** Las obras que se llaman así, la más probable primero. [problem]: por qué no hay ninguna, si lo dice el servidor. */
    data class Works(override val title: String, val works: List<FinderWork>, val problem: String? = null) : FinderSearch

    /** Las fichas que hay en las fuentes. */
    data class Found(override val title: String, val candidates: List<FinderCandidate>) : FinderSearch
}

/** Lo que el servidor está añadiendo, o lo último que añadió. [elapsed]: lo que lleva, como «1 min 5 s». */
data class FinderJob(val title: String, val status: Status, val log: List<String>, val waiting: Int = 0, val elapsed: String? = null) {
    enum class Status { RUNNING, DONE, FAILED }
}

/**
 * Cliente de manga-add, el buscador del homelab: se le dice qué obra se quiere y él la busca en las fuentes en español, la
 * añade con las que mejor la tengan, las de España primero, y la descarga. De ahí pasa a Kavita.
 *
 * El servicio contesta con páginas web, que se leen en [FinderPages]. Hace una búsqueda y un trabajo a la vez, y
 * siguen en el servidor aunque se cierre la app.
 */
class MangaFinder(private val settings: SettingsRepository, http: OkHttpClient) {

    private val session = SessionCookies()
    private val http = http.newBuilder().followRedirects(false).cookieJar(session).build()

    val configured: Flow<Boolean> = settings.servers.map { it.finderUrl.isNotBlank() && it.finderUser.isNotBlank() }

    /** Lo último que se ha pedido desde la app: lo que haya de antes en el servidor no se enseña. */
    @Volatile
    private var searchedTitle: String? = null

    @Volatile
    private var jobOrdered = false

    /** Comprueba la dirección, el usuario y la contraseña. */
    suspend fun check(): Result<Unit> = runCatchingCancellable { withContext(Dispatchers.IO) { login(settings.servers.first()) } }

    /** Pregunta qué obras se llaman así. Un servidor de antes no lo sabe y contesta con otra página: en ese se mira en las fuentes. */
    suspend fun startSearch(title: String, onlySpain: Boolean) {
        val clean = title.tidy()
        if (submit("/buscar", "titulo" to clean, onlySpain = onlySpain).endsWith("/candidatos")) searchedTitle = clean
        else searchSources(clean, onlySpain)
    }

    /** Busca en las fuentes, para lo que no sale en los catálogos. Tarda bastante más. */
    suspend fun searchSources(title: String, onlySpain: Boolean) {
        val clean = title.tidy()
        submit("/anadir", "titulo" to clean, "modo" to "elegir", onlySpain = onlySpain)
        searchedTitle = clean
    }

    private fun String.tidy() = trim().replace(Regex("\\s+"), " ")

    suspend fun search(): FinderSearch {
        val search = FinderPages.search(page("/candidatos"))
        if (search is FinderSearch.Running) searchedTitle = search.title
        return if (search.title == searchedTitle) search else FinderSearch.None
    }

    /** Añade la obra: el servidor escoge las fuentes. */
    suspend fun add(work: FinderWork, onlySpain: Boolean) =
        order("/anadir_obra", "obra" to work.id, "nombre" to work.title, onlySpain = onlySpain)

    /** Añade la obra de esa ficha, que será la primera fuente de su grupo si numera como las demás. */
    suspend fun add(candidate: FinderCandidate, onlySpain: Boolean) = order(
        "/elegir", "id" to "${candidate.id}", "titulo" to (searchedTitle ?: candidate.title), "nombre" to candidate.title, onlySpain = onlySpain,
    )

    /** Añade la obra sin elegir ficha: el servidor se queda con la mejor. */
    suspend fun addBest(title: String, onlySpain: Boolean) = order("/anadir", "titulo" to title, "modo" to "auto", onlySpain = onlySpain)

    suspend fun addNovel(titleOrLink: String) = order("/novela_anadir", "titulo" to titleOrLink)

    suspend fun job(): FinderJob? = FinderPages.job(page("/trabajo"))?.takeIf {
        if (it.status == FinderJob.Status.RUNNING) jobOrdered = true
        jobOrdered
    }

    /** Las portadas de lo encontrado solo se sirven con la sesión iniciada. */
    fun authorizeImage(request: Request): Request {
        val cookies = session.loadForRequest(request.url)
        if (cookies.isEmpty()) return request
        return request.newBuilder().header("Cookie", cookies.joinToString("; ") { "${it.name}=${it.value}" }).build()
    }

    private suspend fun order(path: String, vararg fields: Pair<String, String>, onlySpain: Boolean = false) {
        submit(path, *fields, onlySpain = onlySpain)
        jobOrdered = true
    }

    private suspend fun page(path: String): Document = withContext(Dispatchers.IO) {
        val server = settings.servers.first()
        read(server, path) ?: run {
            login(server)
            read(server, path) ?: throw IOException("El buscador no mantiene la sesión")
        }
    }

    /** La página, o null si pide iniciar sesión. */
    private fun read(server: ServerSettings, path: String): Document? {
        val url = server.url(path)
        return http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            when {
                response.isRedirect -> null
                response.isSuccessful -> Jsoup.parse(response.body.string(), url)
                else -> throw IOException("HTTP ${response.code}")
            }
        }
    }

    /** Manda una orden y devuelve la página a la que lleva. */
    private suspend fun submit(path: String, vararg fields: Pair<String, String>, onlySpain: Boolean): String = withContext(Dispatchers.IO) {
        val server = settings.servers.first()
        val form = fields.toList() + if (onlySpain) listOf("solo_espana" to "1") else emptyList()
        var answer = post(server, path, form)
        if (answer.code == UNAUTHORIZED) {
            login(server)
            answer = post(server, path, form)
        }
        if (answer.code !in REDIRECTS) throw IOException("HTTP ${answer.code}")
        answer.location
    }

    /** Si falla no se reintenta: el servidor bloquea la dirección tras varios intentos. */
    private fun login(server: ServerSettings) {
        session.clear()
        when (val code = post(server, "/login", listOf("username" to server.finderUser, "password" to server.finderPassword)).code) {
            in REDIRECTS -> Unit
            UNAUTHORIZED -> throw SourceAuthException("Usuario o contraseña del buscador incorrectos")
            TOO_MANY -> throw IOException("Demasiados intentos de entrar en el buscador: prueba más tarde")
            else -> throw IOException("HTTP $code")
        }
    }

    private class Answer(val code: Int, val location: String)

    private fun post(server: ServerSettings, path: String, fields: List<Pair<String, String>>): Answer {
        val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        return http.newCall(Request.Builder().url(server.url(path)).post(form).build()).execute().use { Answer(it.code, it.header("Location").orEmpty()) }
    }

    private fun ServerSettings.url(path: String) = normalizeBaseUrl(finderUrl) + path

    private class SessionCookies : CookieJar {
        @Volatile
        private var cookies: List<Cookie> = emptyList()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            this.cookies = this.cookies.filter { old -> cookies.none { it.name == old.name } } + cookies
        }

        override fun loadForRequest(url: HttpUrl) = cookies.filter { it.matches(url) }

        fun clear() {
            cookies = emptyList()
        }
    }

    private companion object {
        val REDIRECTS = 300..399
        const val UNAUTHORIZED = 401
        const val TOO_MANY = 429
    }
}

/** Lee las páginas de manga-add (`manga-web.py`): la de lo encontrado y la del trabajo en marcha. */
internal object FinderPages {
    private val JSON = Json { ignoreUnknownKeys = true }
    private val QUOTED = Regex("«(.*)»")
    private val CHAPTERS = Regex("(\\d+) cap")
    private val SECONDS = Regex("(\\d+) s")

    fun search(page: Document): FinderSearch {
        val title = page.selectFirst("h1")?.text()?.let { QUOTED.find(it) }?.groupValues?.get(1) ?: return FinderSearch.None
        val works = page.selectFirst("[data-busqueda=obras]") != null
        if (page.isWorking()) {
            val seconds = page.selectFirst(".estado-t .chip")?.text()?.let { SECONDS.find(it) }?.groupValues?.get(1)?.toIntOrNull()
            return FinderSearch.Running(title, seconds ?: 0, page.log().lastOrNull().orEmpty(), works)
        }
        if (works) return FinderSearch.Works(title, page.select("[data-obra]").mapNotNull(::work), page.selectFirst(".aviso.mal")?.text())
        return FinderSearch.Found(title, page.select(".cand").mapNotNull(::candidate))
    }

    private fun work(card: Element): FinderWork? =
        runCatching { JSON.decodeFromString<FinderWork>(card.attr("data-obra")) }.getOrNull()?.copy(cover = card.cover())

    private fun candidate(card: Element): FinderCandidate? {
        val id = card.selectFirst("input[name=id]")?.attr("value")?.toLongOrNull() ?: return null
        return FinderCandidate(
            id = id,
            title = card.selectFirst("input[name=nombre]")?.attr("value").orEmpty(),
            source = card.selectFirst(".fuente")?.text().orEmpty(),
            fromSpain = card.selectFirst(".chip.es") != null,
            chapters = card.select(".chip").firstNotNullOfOrNull { CHAPTERS.find(it.text()) }?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            cover = card.cover(),
            owned = card.hasClass("tienes"),
        )
    }

    private fun Element.cover() = selectFirst("img")?.absUrl("src")?.ifEmpty { null }

    fun job(page: Document): FinderJob? {
        val title = page.selectFirst("h1")?.text() ?: return null
        val status = when {
            page.isWorking() -> FinderJob.Status.RUNNING
            page.selectFirst(".estado-t")?.text().orEmpty().contains("error") -> FinderJob.Status.FAILED
            else -> FinderJob.Status.DONE
        }
        val elapsed = page.selectFirst(".estado-t .chip")?.text()?.takeIf { status == FinderJob.Status.RUNNING }
        return FinderJob(title, status, page.log(), waiting = page.select("ul.cola li").size, elapsed = elapsed)
    }

    private fun Document.isWorking() = selectFirst(".estado-t .giro") != null

    private fun Document.log() = selectFirst("pre")?.wholeText().orEmpty().lines().map(String::trim).filter(String::isNotEmpty)
}
