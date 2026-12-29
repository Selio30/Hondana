package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesVolumesEntity
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.tracker.mal.malIdFromUrl
import java.io.IOException
import java.time.LocalDate
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** Los tomos de una obra: la portada de cada uno y a cuál pertenece cada capítulo, hasta donde se sepa. */
@Serializable
data class WorkVolumes(
    /** Tomo → dirección de su portada. */
    val covers: Map<Int, String> = emptyMap(),
    /** De qué tomo es cada capítulo, por orden. */
    val chapters: List<Place> = emptyList(),
    /** El último capítulo publicado que se conoce, aunque aún no esté en ningún tomo. */
    val last: Float = 0f,
    /** Cómo se preguntó ([FORMAT]). Lo guardado de otra forma se vuelve a pedir. */
    val format: Int = 0,
    /** Si la obra lleva dos numeraciones, hasta qué capítulo llega cada idioma: unos siguen una y otros, la otra. */
    val ends: List<Float> = emptyList(),
) {
    @Serializable
    data class Place(val chapter: Float, val volume: Int)

    companion object {
        /** 1: con los capítulos retirados. 2: sin confundir ediciones ni numeraciones. 3: con dónde acaba cada numeración. 4: con la normal, si solo se encuentra la de color. */
        const val FORMAT = 4
    }

    /** Un tomo, y si se sabe que el capítulo es de él o solo se calcula. */
    data class Tome(val volume: Int, val isExact: Boolean)

    /** La portada de un tomo o, si aún no la tiene, la del último de antes. */
    fun coverOf(volume: Int): String? = covers.filterKeys { it <= volume }.maxByOrNull { it.key }?.value

    /** El tomo de [chapter], para su portada: la de los que aún no están en ninguno es la del último. */
    fun volumeOf(chapter: Float, inLibrary: Float): Int? = tomeOf(chapter, inLibrary)?.volume ?: covers.keys.maxOrNull() ?: chapters.lastOrNull()?.volume

    /**
     * De qué tomo es [chapter]. Si no se sabe, se calcula con los conocidos de antes y de después: a sus tomos se les da lo que les falte para ser
     * como los demás ([usual]), y el resto se reparte entre los de en medio. Con obras de verdad acierta unos nueve de cada diez, y los otros
     * bailan en uno. null si no se sabe nada o si aún no está en ninguno, porque va detrás del último que ha salido. [inLibrary]: el último
     * capítulo que hay en la biblioteca.
     */
    fun tomeOf(chapter: Float, inLibrary: Float): Tome? {
        val at = chapters.binarySearchBy(chapter) { it.chapter }
        if (at >= 0) return Tome(chapters[at].volume, isExact = true)
        val before = chapters.getOrNull(-at - 2)
        val after = chapters.getOrNull(-at - 1)
        if (before != null && before.volume == after?.volume) return Tome(before.volume, isExact = true)
        val from = before?.volume ?: 0
        val to = after?.volume ?: (top + 1)
        if (after == null && from >= top) return null
        val first = if (before == null) 0f else floor(before.chapter)
        val rest = end(maxOf(inLibrary, chapter)) - first
        var usual = usual(from, after?.volume ?: from) ?: (rest / (top - from)).coerceAtLeast(1f)
        var start = spans[from]?.room(usual) ?: 0f
        // Demasiados capítulos para los tomos que quedan: es que ahí llevan más.
        if (after == null && (rest - start) / usual - (top - from) > LOOSE_MAX) usual = (rest - start) / (top - from)
        val middle = usual * (to - from - 1)
        var end = spans[after?.volume]?.room(usual) ?: 0f
        if (start + middle + end == 0f) { start = 1f; end = 1f }
        // Un capítulo ocupa del anterior a él. Si se sabe dónde acaba el hueco, se llena justo; si no, hasta donde llegue el último tomo.
        val x = (chapter - HALF - first) * if (after == null) 1f else (start + middle + end) / (ceil(after.chapter) - first - 1).coerceAtLeast(1f)
        val volume = when {
            x < start -> from
            x < start + middle -> from + 1 + ((x - start) / usual).toInt()
            else -> to
        }.coerceIn(maxOf(1, from), to)
        return if (volume > top) null else Tome(volume, isExact = false)
    }

    /**
     * Hasta qué capítulo llega la numeración que se lleva en casa, donde el último es [inLibrary]: de [ends], la que acaba más cerca. El 246 de
     * One Punch-Man es el último si se cuenta como en español, y aún le quedarían 72 contando de la otra forma.
     */
    private fun end(inLibrary: Float): Float = maxOf(ends.filter { it >= inLibrary - MAX_LEAD }.minOrNull() ?: last, inLibrary)

    /** El último tomo que ha salido. */
    private val top: Int get() = maxOf(covers.keys.maxOrNull() ?: 0, chapters.lastOrNull()?.volume ?: 0)

    /**
     * Hay obras con dos numeraciones, la de los tomos y la de la web, como One Punch-Man: detrás del último tomo quedarían capítulos para diez más.
     * De [loose], los que no llevan tomo, los del final son de la otra. Desde que empiezan, lo que se sabe de los tomos no vale para ellos.
     */
    fun withoutOtherNumbering(loose: List<Float>): WorkVolumes {
        val known = chapters.lastOrNull() ?: return this
        val usual = pace(spans.starts()) ?: return this
        if ((last - known.chapter) / usual - (top - known.volume) <= LOOSE_MAX) return this
        val numbers = loose.mapTo(HashSet()) { it.toInt() }
        var count = 0
        // Casi todos los que hay de ahí al final están sueltos. Alguno de más atrás es solo que nadie le puso el tomo.
        val from = (last.toInt() downTo 1).filter { if (it in numbers) count++; it in numbers && count >= (last.toInt() - it + 1) * ALMOST_ALL }.minOrNull() ?: return this
        return copy(chapters = chapters.filter { it.chapter < from })
    }

    /** De qué capítulo a cuál se conoce un tomo, y si por delante y por detrás faltan por saber. */
    private class Span(val first: Float, val last: Float, val openBefore: Boolean, val openAfter: Boolean) {
        /** Los que le faltan por un lado para tener [usual]. */
        fun room(usual: Float): Float = (usual - (last - first + 1)).coerceAtLeast(0f) / if (openBefore && openAfter) 2 else 1
    }

    private val spans: Map<Int, Span> by lazy {
        chapters.indices.groupBy { chapters[it].volume }.mapValues { (_, at) ->
            val first = chapters[at.first()].chapter
            val last = chapters[at.last()].chapter
            val previous = chapters.getOrNull(at.first() - 1)?.chapter ?: 0f
            val next = chapters.getOrNull(at.last() + 1)?.chapter
            Span(first, last, openBefore = previous < first - 1, openAfter = next == null || next > last + 1)
        }
    }

    /** Cuántos capítulos lleva un tomo por esa zona: hay obras que empiezan con tomos cortos y acaban con largos. null si se conocen pocos. */
    private fun usual(from: Int, to: Int): Float? {
        val starts = spans.starts()
        return pace(starts.filter { it.first in from - NEAR..to + NEAR }) ?: pace(starts)
    }

    /** Cada tomo y su primer capítulo conocido. */
    private fun Map<Int, Span>.starts(): List<Pair<Int, Float>> = entries.sortedBy { it.key }.map { it.key to it.value.first }

    private fun pace(starts: List<Pair<Int, Float>>): Float? {
        val volumes = if (starts.isEmpty()) 0 else starts.last().first - starts.first().first
        return if (volumes < ENOUGH) null else ((starts.last().second - starts.first().second) / volumes).coerceAtLeast(1f)
    }
}

private const val HALF = 0.5f

/** Hasta cuántos tomos más allá del hueco se mira, y cuántos hay que conocer para fiarse. */
private const val NEAR = 6
private const val ENOUGH = 3

/** Para cuántos tomos puede haber capítulos detrás del último que ha salido. Lo normal son dos o tres. */
private const val LOOSE_MAX = 5

/** Cuántos capítulos puede llevar la biblioteca de ventaja a los idiomas que cuentan como ella: los suele tener antes. */
private const val MAX_LEAD = 10
private const val ALMOST_ALL = 0.9f

/**
 * Quita los que no cuadran: al avanzar de capítulo no se puede bajar de tomo, y en MangaDex hay alguno mal puesto. De todos, se queda con la
 * serie más larga que nunca baja.
 */
internal fun List<WorkVolumes.Place>.consistent(): List<WorkVolumes.Place> {
    val ends = ArrayList<Int>() // en cuál acaba la mejor serie de cada longitud
    val before = IntArray(size)
    for (i in indices) {
        val at = ends.binarySearch { if (this[it].volume > this[i].volume) 1 else -1 }.inv() // detrás de los iguales
        before[i] = if (at > 0) ends[at - 1] else -1
        if (at == ends.size) ends += i else ends[at] = i
    }
    return generateSequence(ends.lastOrNull()) { before[it].takeIf { p -> p >= 0 } }.map { this[it] }.toList().asReversed()
}

/**
 * El tomo de cada capítulo suelto de una serie, y su portada. De qué tomo es lo dicen el servidor, el nombre del capítulo y MangaDex.
 *
 * Mandan los dos primeros: es el de la edición que hay en casa. Si solo lo llevan unos pocos, valen los que cuadren con lo que se calcularía sin
 * ellos: Kavita toma a veces por tomo otra cosa, como la temporada. Si MangaDex no sabe nada y son de varios tomos, valen: hay quien lo pone solo
 * en el primer capítulo y en el último de cada uno.
 */
internal class LooseVolumes(chapters: List<ChapterEntity>, private val work: WorkVolumes) {

    private val last = chapters.maxOfOrNull { it.number } ?: 0f

    /** Los números que salen en más de un tomo, porque la cuenta vuelve a empezar en cada uno. */
    private val repeated: Set<Float>
    private val known: WorkVolumes

    init {
        val said = chapters.mapNotNull { c -> c.tome?.let { WorkVolumes.Place(c.number, it) } }
        repeated = said.distinct().groupingBy { it.chapter }.eachCount().filterValues { it > 1 }.keys
        val most = said.size * 2 > chapters.indexOfLast { it.tome != null }
        val alone = work.covers.isEmpty() && work.chapters.isEmpty() && said.distinctBy { it.volume }.size >= ENOUGH
        val valid = said.filter { it.chapter !in repeated && (most || alone || isLikely(it)) }
        known = work.copy(chapters = (valid + work.chapters).distinctBy { it.chapter }.sortedBy { it.chapter }.consistent())
    }

    fun coverOf(chapter: ChapterEntity): String? =
        (if (chapter.number in repeated) chapter.tome else known.volumeOf(chapter.number, last))?.let(work::coverOf)

    /** null si no se sabe, o si aún no está en ninguno. */
    fun tomeOf(chapter: ChapterEntity): WorkVolumes.Tome? =
        if (chapter.number in repeated) chapter.tome?.let { WorkVolumes.Tome(it, isExact = true) } else known.tomeOf(chapter.number, last)

    private fun isLikely(place: WorkVolumes.Place): Boolean {
        val expected = work.volumeOf(place.chapter, last) ?: return false
        return abs(expected - place.volume) <= maxOf(1, expected / 4)
    }

    /** El que da el servidor o, si no lo sabe, el que lleve en el nombre: «Vol.12 Ch.101». */
    private val ChapterEntity.tome: Int? get() = (volume?.toInt() ?: IN_TITLE.find(title)?.groupValues?.get(1)?.toIntOrNull())?.takeIf { it > 0 }

    private companion object {
        val IN_TITLE = Regex("""\b(?:vol(?:ume|umen)?\.?|tomo)\s*(\d+)""", RegexOption.IGNORE_CASE)
    }
}

/**
 * De qué tomo es cada capítulo y la portada de cada tomo, para las series que en el servidor van por capítulos sueltos ([LooseVolumes]). Lo
 * dice MangaDex, sin cuenta. Se vuelve a mirar cada día, por si ha salido otro tomo.
 */
class VolumeCatalog(private val db: HondanaDatabase, private val covers: VolumeCovers, private val mangaDex: MangaDex, private val now: () -> Long = System::currentTimeMillis) {

    /** [opened]: se está viendo su ficha, así que también si lo que toca leer es un tomo entero. */
    suspend fun update(series: List<SeriesEntity>, opened: Boolean = false) {
        for (s in series) {
            val saved = db.seriesVolumesDao().get(s.id)
            if (saved != null && now() - saved.checkedAtEpochMs < EVERY_MS && read(saved).format == WorkVolumes.FORMAT) continue
            val chapters = db.chapterDao().forSeries(s.id)
            if (if (opened) chapters.none(VolumeCovers::isNumbered) else VolumeCovers.place(chapters)?.let(VolumeCovers::isNumbered) != true) continue
            val urls = s.externalLinks.lines()
            val links = db.trackLinkDao().forSeries(s.id).associate { it.tracker to it.remoteId }
            val aniListId = links[TrackRepository.ANILIST] ?: urls.firstNotNullOfOrNull(AniListLoginCoordinator::idFromUrl)
            val malId = links[TrackRepository.MAL] ?: urls.firstNotNullOfOrNull(::malIdFromUrl)
            val id = urls.firstNotNullOfOrNull(MangaDex::idFromUrl)
            // Sin ninguna ficha no hay forma de reconocer la obra. En cuanto se vincule se busca, sin esperar al día siguiente.
            if (aniListId == null && malId == null && id == null) continue
            val found = runCatchingCancellable { mangaDex.volumes(s.title, aniListId, malId, id) }
                .getOrElse { if (it.isServerDown() || it is SSLException) return else continue } // hay redes que no dejan llegar a MangaDex
            // Si ahora no sale nada se queda lo que hubiera.
            val volumes = (found ?: saved?.let(::read) ?: WorkVolumes()).copy(format = WorkVolumes.FORMAT)
            db.seriesVolumesDao().save(SeriesVolumesEntity(s.id, JSON.encodeToString(WorkVolumes.serializer(), volumes), now()))
            covers.refresh(s.id)
        }
    }

    companion object {
        private const val EVERY_MS = 24 * 60 * 60_000L
        private val JSON = Json { ignoreUnknownKeys = true }

        fun read(saved: SeriesVolumesEntity): WorkVolumes = runCatching { JSON.decodeFromString(WorkVolumes.serializer(), saved.volumes) }.getOrDefault(WorkVolumes())
    }
}

/** Lo que hace falta de la API de MangaDex (https://api.mangadex.org), que admite cinco peticiones por segundo. */
class MangaDex(private val http: OkHttpClient, private val userAgent: String, private val baseUrl: String = "https://api.mangadex.org", private val waitMs: Long = 250) {

    /** Los tomos de la obra, o null si no se encuentra. Se busca por el título, pero solo vale si es la misma ficha de AniList o MyAnimeList. */
    suspend fun volumes(title: String, aniListId: Long?, malId: Long?, id: String?): WorkVolumes? {
        val work = find(title, aniListId, malId, id) ?: return null
        val workId = work.text("id") ?: return null
        val language = work.child("attributes")?.text("originalLanguage")
        val covers = covers(workId, language).ifEmpty { covers(workId, null) }
        // También los retirados: conservan su tomo, y de las obras más conocidas apenas queda otra cosa.
        val aggregate = (get("manga/$workId/aggregate", "includeUnavailable" to "1") as? JsonObject)?.get("volumes").values()
        /** Capítulo, su tomo (0 si no lo tiene) y en cuántas subidas pone ese. */
        val places = aggregate.flatMap { volume ->
            volume["chapters"].values().mapNotNull { c -> c.text("chapter")?.toFloatOrNull()?.let { Triple(it, volume.text("volume")?.toIntOrNull() ?: 0, c.text("count")?.toIntOrNull() ?: 1) } }
        }
        val all = WorkVolumes(
            covers = covers,
            // Si no se ponen de acuerdo, el que más se repite.
            chapters = places.filter { it.second > 0 }.sortedByDescending { it.third }.distinctBy { it.first }
                .sortedBy { it.first }.map { (chapter, volume) -> WorkVolumes.Place(chapter, volume) }.consistent(),
            last = places.maxOfOrNull { it.first } ?: 0f,
        )
        val known = all.withoutOtherNumbering(places.filter { it.second <= 0 }.map { it.first })
        return (if (known === all) all else known.copy(ends = ends(workId))).takeIf { it.covers.isNotEmpty() || it.chapters.isNotEmpty() }
    }

    /** Hasta qué capítulo llega cada idioma. Solo los que siguen al día: donde se quedó uno que se dejó a medias no acaba nada. */
    private suspend fun ends(workId: String): List<Float> {
        val feed = get("manga/$workId/feed", "order[chapter]" to "desc", "limit" to "$FEED", "includeUnavailable" to "1", *RATINGS) as? JsonObject
        val chapters = feed?.get("data").values().mapNotNull { it.child("attributes") }.filter { it.text("chapter")?.toFloatOrNull() != null }
        // Vienen de mayor a menor: el primero de cada idioma es el último que tiene.
        val newest = chapters.distinctBy { it.text("translatedLanguage") }
        val today = newest.maxOfOrNull { it.uploaded } ?: return emptyList()
        return newest.filter { today - it.uploaded <= UP_TO_DATE_DAYS }.mapNotNull { it.text("chapter")?.toFloatOrNull() }.distinct().sorted()
    }

    private suspend fun find(title: String, aniListId: Long?, malId: Long?, id: String?): JsonObject? {
        fun JsonObject.link(site: String) = child("attributes")?.child("links")?.text(site)
        if (aniListId != null || malId != null) {
            val found = get("manga", "title" to title.replace(SIGNS, " ").take(MAX_TITLE), "limit" to "20", *RATINGS)
            // La edición a color lleva la misma ficha y otros tomos: solo vale si es la que se tiene.
            val color = IN_COLOR.containsMatchIn(title)
            (found as? JsonObject)?.get("data").values()
                .filter { aniListId != null && it.link("al") == "$aniListId" || malId != null && it.link("mal") == "$malId" }
                .minByOrNull { it.isInColor != color }
                ?.let { return (if (it.isInColor && !color) normalEdition(it) else null) ?: it }
        }
        val work = id?.let { get("manga/$it") as? JsonObject }?.child("data") ?: return null
        // El enlace lo pone Komf, que a veces se equivoca de obra.
        return work.takeIf { aniListId == null || it.link("al").let { al -> al == null || al == "$aniListId" } }
    }

    private val JsonObject.isInColor: Boolean
        get() = child("attributes")?.get("tags").values().any { tag -> IN_COLOR.containsMatchIn(tag.child("attributes")?.child("name")?.text("en").orEmpty()) }

    /** Hay obras en las que solo la edición a color lleva puesta la ficha, como Demon Slayer, y ella misma dice cuál es la normal. null si no la tiene. */
    private suspend fun normalEdition(inColor: JsonObject): JsonObject? =
        inColor["relationships"].values().firstOrNull { it.text("related") == "monochrome" }?.text("id")?.let { get("manga/$it") as? JsonObject }?.child("data")

    private suspend fun covers(workId: String, language: String?): Map<Int, String> {
        val all = ArrayList<JsonObject>()
        do {
            val page = get("cover", "manga[]" to workId, "limit" to "$PAGE", "offset" to "${all.size}", *listOfNotNull(language?.let { "locales[]" to it }).toTypedArray()) as? JsonObject
            val items = page?.get("data").values()
            all += items
        } while (items.size == PAGE)
        // De un tomo puede haber varias, de otras ediciones: la primera que se subió.
        return all.mapNotNull { it.child("attributes") }.sortedBy { it.text("createdAt") }.mapNotNull { a ->
            val volume = a.text("volume")?.toIntOrNull()?.takeIf { it > 0 }
            val file = a.text("fileName")
            if (volume != null && file != null) volume to "$IMAGES/$workId/$file.512.jpg" else null
        }.distinctBy { it.first }.sortedBy { it.first }.toMap()
    }

    private suspend fun get(path: String, vararg params: Pair<String, String>): JsonElement? = withContext(Dispatchers.IO) {
        delay(waitMs)
        val url = "$baseUrl/$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) throw IOException("MangaDex: HTTP ${response.code}")
            Json.parseToJsonElement(response.body.string())
        }
    }

    companion object {
        private const val IMAGES = "https://uploads.mangadex.org/covers"
        private const val PAGE = 100
        private const val FEED = 500
        private const val UP_TO_DATE_DAYS = 180
        private const val MAX_TITLE = 80
        private val SIGNS = Regex("[~:!?,]")
        private val IN_COLOR = Regex("colou?r", RegexOption.IGNORE_CASE)
        private val RATINGS = listOf("safe", "suggestive", "erotica", "pornographic").map { "contentRating[]" to it }.toTypedArray()

        fun idFromUrl(url: String): String? = Regex("""mangadex\.org/title/([0-9a-f-]{36})""").find(url)?.groupValues?.get(1)

        private fun JsonObject.child(name: String) = get(name) as? JsonObject
        private fun JsonObject.text(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull

        /** El día en que se subió, o 0 si no lo dice. */
        private val JsonObject.uploaded: Long get() = runCatching { LocalDate.parse(text("createdAt").orEmpty().take(10)).toEpochDay() }.getOrDefault(0)

        /** Una lista, o un objeto cuyas claves dan igual: vacío, MangaDex lo devuelve como lista. */
        private fun JsonElement?.values(): List<JsonObject> = when (this) {
            is JsonObject -> values.filterIsInstance<JsonObject>()
            is JsonArray -> filterIsInstance<JsonObject>()
            else -> emptyList()
        }
    }
}
