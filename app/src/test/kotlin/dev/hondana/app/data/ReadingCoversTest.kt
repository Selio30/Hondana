package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesVolumesEntity
import dev.hondana.core.database.cover
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Leer series enteras, de principio a fin, y ver qué portada queda en cada momento. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReadingCoversTest {

    @get:Rule val app = TestApp()

    private val book = File("x")

    private fun add(vararg chapters: FakeKavita.Chapter, novel: Boolean = false): SeriesEntity = app.add(FakeKavita.Series(1, "Obra", chapters.toList(), novel = novel)).single()
    private fun volumes(count: Int, epub: File? = null) = (1..count).map { FakeKavita.Chapter(it, volume = it.toFloat(), epub = epub) }.toTypedArray()
    private fun loose(numbers: IntRange) = numbers.map { FakeKavita.Chapter(100 + it, number = it.toFloat()) }.toTypedArray()

    /** Lo que dice MangaDex: los tomos que hay y de cuál son algunos capítulos. */
    private fun mangaDex(s: SeriesEntity, volumes: Int, vararg places: Pair<Float, Int>) = app.run {
        val work = WorkVolumes((1..volumes).associateWith { "https://md/md$it" }, places.map { WorkVolumes.Place(it.first, it.second) }, places.lastOrNull()?.first ?: 0f)
        app.db.seriesVolumesDao().save(SeriesVolumesEntity(s.id, Json.encodeToString(WorkVolumes.serializer(), work), System.currentTimeMillis()))
        app.get<VolumeCovers>().refresh(s.id)
    }

    /** V1003: la del volumen 1003 (el del capítulo 3); C6: la del capítulo 6; md4: la del tomo 4 en MangaDex. */
    private fun shown(s: SeriesEntity): String {
        app.awaitCovers()
        return app.run { app.db.seriesDao().get(s.id)!!.cover }!!.substringAfterLast('/')
            .replace("volume-cover?volumeId=", "V").replace("chapter-cover?chapterId=", "C").replace("series-cover?seriesId=1", "serie")
    }

    private fun read(chapter: ChapterEntity, completed: Boolean) =
        app.run { app.get<ProgressRepository>().save(app.db.chapterDao().get(chapter.id)!!, if (completed) 20 else 5, completed) }

    /** Lee [count] en el orden de la app, cada uno en dos veces, y dice las portadas por las que se va pasando. */
    private fun follow(s: SeriesEntity, count: Int = app.chapters(s).size): String {
        val seen = mutableListOf(shown(s))
        repeat(count) {
            val chapter = app.chapters(s).nextToRead()!!
            read(chapter, completed = false); seen += shown(s)
            read(chapter, completed = true); seen += shown(s)
        }
        return seen.filterIndexed { i, cover -> i == 0 || seen[i - 1] != cover }.joinToString(" ")
    }

    @Test fun `una novela va tomo a tomo, y los extras llevan la suya`() {
        val s = add(*volumes(4, book), FakeKavita.Chapter(5, volume = 4.5f, epub = book), FakeKavita.Chapter(6, volume = 100_000f, epub = book), FakeKavita.Chapter(7, volume = 100_000f, epub = book), novel = true)
        assertEquals("V1001 V1002 V1003 V1004 V1005 C6 C7", follow(s))
    }

    @Test fun `el tomo 0 también tiene la suya`() {
        val s = add(FakeKavita.Chapter(9, volume = 0f, epub = book), *volumes(2, book), novel = true)
        assertEquals("V1009 V1001 V1002", follow(s))
    }

    @Test fun `de los tomos enteros se pasa a los capítulos sueltos sin volver al principio`() {
        val s = add(*volumes(3), *loose(20..26), FakeKavita.Chapter(90, volume = 100_000f, title = "Extra"))
        assertEquals("V1001 V1002 V1003", follow(s))
    }

    @Test fun `y si se sabe de qué tomo son, con la suya desde el primero`() {
        val s = add(*volumes(3), *loose(20..26), FakeKavita.Chapter(90, volume = 100_000f, title = "Extra"))
        mangaDex(s, 5, 1f to 1, 19f to 3, 20f to 4, 24f to 4, 25f to 5)
        assertEquals("V1001 V1002 V1003", follow(s, 2))
        read(app.chapters(s)[2], completed = true)
        assertEquals("al acabar el último tomo entero ya toca el siguiente", "md4", shown(s))
        assertEquals("md4 md5", follow(s))
    }

    @Test fun `el tomo que dice el servidor manda sobre lo que se calcula`() {
        // Tomos de un capítulo y de cuatro: repartidos por igual saldrían otros.
        val s = add(*listOf(1, 2, 3, 3, 3, 3).mapIndexed { i, v -> FakeKavita.Chapter(i + 1, volume = v.toFloat(), number = i + 1f) }.toTypedArray(), *loose(7..9))
        assertEquals("serie", follow(s, 0))
        mangaDex(s, 4)
        assertEquals("sin empezar, la del primero", "md1 md2 md3", follow(s, 5))
        assertEquals("los que aún no lo llevan, a continuación", "md3 md4", follow(s))
    }

    @Test fun `el tomo que va en el nombre del capítulo también vale`() {
        val names = listOf("Vol.1 Ch.1 - Perro", "Vol. 2 Ch.2", "Volumen 3, capítulo 3", "vol 3 ch 4", "Tomo 3 · 5", "Vol.3 Ch.6", "Ch.7 - Volver", "Ch.8")
        val s = add(*names.mapIndexed { i, name -> FakeKavita.Chapter(i + 1, number = i + 1f, title = name) }.toTypedArray())
        mangaDex(s, 4)
        assertEquals("md1 md2 md3", follow(s, 5))
        assertEquals("los que no lo dicen, a continuación", "md3 md4", follow(s))
    }

    @Test fun `si la cuenta vuelve a empezar en cada tomo no se confunden`() {
        val s = add(*(1..9).map { FakeKavita.Chapter(it, volume = (it - 1) / 3 + 1f, number = (it - 1) % 3 + 1f) }.toTypedArray())
        mangaDex(s, 3)
        assertEquals("md1 md2 md3", follow(s))
    }

    @Test fun `un número de tomo suelto que no cuadra no descoloca a los demás`() {
        // «S3», de tercera temporada, Kavita lo toma por el tomo 3.
        val s = add(*loose(1..60), FakeKavita.Chapter(1, volume = 3f, number = 40.5f))
        mangaDex(s, 12) // a cinco capítulos por tomo
        app.run { app.get<SeriesRepository>().setProgress(s.id, 29) }
        assertEquals("md6", shown(s))
        app.run { app.get<SeriesRepository>().setProgress(s.id, 40) }
        assertEquals("md9", shown(s))
    }

    @Test fun `un extra marcado de paso con los demás no adelanta el tomo`() {
        val s = add(*loose(1..11), FakeKavita.Chapter(1, number = 50.5f))
        mangaDex(s, 12) // a cinco capítulos por tomo
        fun mark(numbers: IntRange) = app.chapters(s).filter { it.number.toInt() in numbers }.let { app.run { app.get<SeriesRepository>().setRead(it, true) } }
        mark(1..50)
        assertEquals("aún no ha llegado lo de en medio", "md3", shown(s))
        app.kavita.series.getValue(1).chapters += loose(12..60)
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals("ni cuando llega", "md3", shown(s))
        mark(12..49)
        assertEquals("ni al acercarse", "md10", shown(s))
        mark(50..50)
        assertEquals("con el 50 leído, ya toca el 51", "md11", shown(s))
    }

    @Test fun `sin red no se queda en blanco, y al volver se pone la que toca`() {
        val s = add(*volumes(4, book), novel = true)
        app.awaitCovers()
        app.kavita.offline = true
        assertEquals("V1001", follow(s, 2))
        app.kavita.offline = false
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals("V1003", shown(s))
    }

    @Test fun `las de los tomos siguientes ya están en el móvil al quedarse sin red`() {
        val s = add(*volumes(6, book), novel = true)
        app.awaitCovers()
        assertEquals("sin empezar no se trae ninguna más", 1, app.images.size)
        read(app.chapters(s).first(), completed = false)
        app.awaitCovers()
        app.kavita.offline = true
        assertEquals("V1001 V1002 V1003 V1004", follow(s, 5))
    }

    @Test fun `al corregir vuelve atrás, y al llegar un tomo nuevo avanza`() {
        val s = add(*volumes(3, book), novel = true)
        follow(s)
        app.run { app.get<SeriesRepository>().setProgress(s.id, 1) }
        assertEquals("V1002", shown(s))
        app.run { app.get<SeriesRepository>().setProgress(s.id, 3) }
        assertEquals("todo leído: el último", "V1003", shown(s))
        app.kavita.series.getValue(1).chapters += FakeKavita.Chapter(4, volume = 4f, epub = book)
        app.run { app.get<SeriesRepository>().refresh(s.id) }
        assertEquals("V1004", shown(s))
        app.run { app.get<SeriesRepository>().setProgress(s.id, 0) }
        assertEquals("V1001", shown(s))
    }

    @Test fun `la elegida a mano no se toca`() {
        val s = add(*volumes(3, book), novel = true)
        app.run { app.db.seriesDao().setCustomCover(s.id, "file:/mia") }
        assertEquals("mia", follow(s))
        app.run { app.db.seriesDao().setCustomCover(s.id, null) }
        assertEquals("y al quitarla sale la del tomo por el que se va", "V1003", shown(s))
    }

    @Test fun `los libros del móvil también llevan la de cada tomo`() {
        val dir = File(app.context.filesDir, "libros")
        val id = app.run {
            app.db.seriesDao().insert(SeriesEntity(sourceId = LocalLibrary.SOURCE_ID, remoteId = "1", title = "Faro", kind = MediaKind.LIGHT_NOVEL, coverUrl = "file:/primera"))
        }
        app.run {
            app.db.chapterDao().insertAll(
                (1..3).map { n ->
                    File(dir, "$n").mkdirs()
                    if (n < 3) File(dir, "$n/${LocalLibrary.COVER}").writeText("$n")
                    ChapterEntity(seriesId = id, sourceId = LocalLibrary.SOURCE_ID, remoteId = "$n", title = "Tomo $n", number = n.toFloat(), volume = null, pageCount = null, isRead = false, lastPageRead = 0, format = ChapterFormat.EPUB, downloadedPath = File(dir, "$n/book.epub").path)
                },
            )
            app.get<VolumeCovers>().refresh(id)
        }
        app.kavita.offline = true
        val s = app.run { app.db.seriesDao().get(id)!! }
        fun folder() = app.run { app.db.seriesDao().get(id)!!.cover }!!.substringBeforeLast('/').substringAfterLast('/')
        assertEquals("1", folder())
        read(app.chapters(s)[0], completed = true)
        assertEquals("2", folder())
        read(app.chapters(s)[1], completed = true)
        assertEquals("el tercero no tiene: la última que se sabe", "2", folder())
    }
}
