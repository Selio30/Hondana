package dev.hondana.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.source.api.SourceAuthException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** El servidor de pruebas contesta con las mismas páginas que genera `manga-web.py`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class MangaFinderTest {

    private val server = MockWebServer()
    private val settings = SettingsRepository(ApplicationProvider.getApplicationContext<Context>(), PlainCipher())
    private lateinit var finder: MangaFinder

    private var sessions = 0
    private var validSession = ""
    /** Un servidor de antes no sabe buscar obras: con lo que no conoce, lleva a la página del trabajo. */
    private var knowsWorks = true
    private var searchPage = NOTHING_SEARCHED
    private var jobPage = NO_JOB
    private val orders = mutableListOf<String>()

    private val service = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val loggedIn = validSession.isNotEmpty() && request.getHeader("Cookie") == "sesion=$validSession"
            val body = request.body.readUtf8()
            return when {
                request.path == "/login" -> if (body != "username=lector&password=buena") MockResponse().setResponseCode(401).setBody("login")
                else {
                    validSession = "s${++sessions}"
                    MockResponse().setResponseCode(303).addHeader("Location", "/").addHeader("Set-Cookie", "sesion=$validSession; Path=/; HttpOnly")
                }
                !loggedIn && request.method == "GET" -> MockResponse().setResponseCode(303).addHeader("Location", "/login")
                !loggedIn -> MockResponse().setResponseCode(401)
                request.path == "/candidatos" -> MockResponse().setBody(searchPage)
                request.path == "/trabajo" -> MockResponse().setBody(jobPage)
                else -> {
                    orders += "${request.path} $body"
                    val searches = request.path == "/buscar" && knowsWorks || "modo=elegir" in body
                    MockResponse().setResponseCode(303).addHeader("Location", if (searches) "/candidatos" else "/trabajo")
                }
            }
        }
    }

    @Before fun setUp() {
        server.dispatcher = service
        server.start()
        save("buena")
        finder = MangaFinder(settings, OkHttpClient())
    }

    private fun save(password: String) = runBlocking {
        settings.save(ServerSettings(finderUrl = server.url("/").toString(), finderUser = "lector", finderPassword = password))
    }

    @After fun tearDown() {
        server.shutdown()
        runBlocking { settings.save(ServerSettings()) }
    }

    @Test fun `busca qué obras hay y añade la que se elige`() = runBlocking {
        assertEquals(FinderSearch.None, finder.search())
        finder.startSearch("  demon   slayer ", onlySpain = false)
        assertEquals(listOf("/buscar titulo=demon%20slayer"), orders.map { it.replace("+", "%20") })

        searchPage = SEARCHING_WORKS
        assertEquals(FinderSearch.Running("demon slayer", 5, "AniList pide esperar 9 segundos…", works = true), finder.search())

        searchPage = WORKS
        val found = finder.search() as FinderSearch.Works
        assertEquals(
            listOf(
                FinderWork(
                    "al87216", "Kimetsu no Yaiba", "Demon Slayer", "Manga", 2016, "Koyoharu Gotouge", "terminada", 207, adult = false,
                    ownedAs = "Demon Slayer: Kimetsu no Yaiba", cover = server.url("/portada/al87216").toString(),
                ),
                FinderWork("mu9", "Kimetsu & \"compañía\"", type = "Manga", status = "en curso"),
            ),
            found.works,
        )
        assertEquals(listOf(true, false), found.works.map { it.owned })

        finder.add(found.works.last(), onlySpain = true)
        assertEquals("/anadir_obra obra=mu9&nombre=Kimetsu+%26+%22compa%C3%B1%C3%ADa%22&solo_espana=1", orders.last())
        jobPage = JOB_DONE
        assertEquals(FinderJob.Status.DONE, finder.job()?.status)
    }

    @Test fun `si no hay ninguna obra dice por qué`() = runBlocking {
        finder.startSearch("xyz", onlySpain = false)
        searchPage = NO_WORKS
        assertEquals(FinderSearch.Works("xyz", emptyList(), "No se conoce ninguna obra que se llame así."), finder.search())
    }

    @Test fun `un servidor que no busca obras busca en las fuentes`() = runBlocking {
        knowsWorks = false
        finder.startSearch("Frieren", onlySpain = true)
        assertEquals(listOf("/buscar titulo=Frieren&solo_espana=1", "/anadir titulo=Frieren&modo=elegir&solo_espana=1"), orders)
        searchPage = CANDIDATES
        assertTrue(finder.search() is FinderSearch.Found)
    }

    @Test fun `busca en las fuentes, enseña cómo va y lee las fichas`() = runBlocking {
        finder.searchSources("Frieren", onlySpain = false)
        assertEquals(listOf("/anadir titulo=Frieren&modo=elegir"), orders)

        searchPage = SEARCHING
        assertEquals(FinderSearch.Running("Frieren", 35, "Contando los capítulos de 2 fichas…"), finder.search())

        searchPage = CANDIDATES
        val base = server.url("/portada/").toString()
        assertEquals(
            FinderSearch.Found(
                "Frieren",
                listOf(
                    FinderCandidate(812, "Sousou no Frieren", "MangaDex", fromSpain = true, chapters = 140, cover = base + "812", owned = true),
                    FinderCandidate(977, "Frieren & Friends", "TuManga", fromSpain = false, chapters = 3, cover = null, owned = false),
                ),
            ),
            finder.search(),
        )
        assertEquals("con iniciar sesión una vez basta", 1, sessions)
    }

    @Test fun `una búsqueda sin resultados no es lo mismo que no haber buscado`() = runBlocking {
        finder.searchSources("asdf", onlySpain = false)
        searchPage = NOTHING_FOUND
        assertEquals(FinderSearch.Found("asdf", emptyList()), finder.search())
    }

    @Test fun `lo que se hizo antes desde la web no se enseña`() = runBlocking {
        searchPage = CANDIDATES
        jobPage = JOB_DONE
        assertEquals(FinderSearch.None, finder.search())
        assertEquals(null, finder.job())
    }

    @Test fun `añade la ficha elegida y sigue el trabajo`() = runBlocking {
        finder.searchSources("Frieren", onlySpain = true)
        searchPage = CANDIDATES
        val chosen = (finder.search() as FinderSearch.Found).candidates.last()
        finder.add(chosen, onlySpain = true)
        assertEquals("/elegir id=977&titulo=Frieren&nombre=Frieren+%26+Friends&solo_espana=1", orders.last())

        jobPage = JOB_RUNNING
        assertEquals(
            FinderJob("Añadir (elegido): Frieren & Friends", FinderJob.Status.RUNNING, listOf("Elegido por ti: «Frieren & Friends» [TuManga]", "Probando que las imágenes se descargan de verdad…"), waiting = 1, elapsed = "1 min 5 s"),
            finder.job(),
        )
        jobPage = JOB_DONE
        assertEquals(FinderJob("Añadir (elegido): Frieren & Friends", FinderJob.Status.DONE, listOf("En cola: 3 capítulos.")), finder.job())
        jobPage = JOB_FAILED
        assertEquals(FinderJob.Status.FAILED, finder.job()?.status)
    }

    @Test fun `deja elegir al servidor y añade novelas`() = runBlocking {
        finder.addBest("Frieren", onlySpain = false)
        finder.addNovel("https://ejemplo.invalid/novela")
        assertEquals(listOf("/anadir titulo=Frieren&modo=auto", "/novela_anadir titulo=https%3A%2F%2Fejemplo.invalid%2Fnovela"), orders)
    }

    @Test fun `si caduca la sesión entra otra vez sin perder la orden`() = runBlocking {
        finder.addBest("Berserk", onlySpain = false)
        validSession = "otra"
        finder.addBest("Frieren", onlySpain = false)
        validSession = "otra más"
        assertEquals(FinderSearch.None, finder.search())
        assertEquals(3, sessions)
        assertEquals(2, orders.size)
    }

    @Test fun `con la contraseña mal no insiste, para que no bloquee la dirección`() = runBlocking {
        save("mala")
        assertTrue(finder.check().exceptionOrNull() is SourceAuthException)
        assertEquals(1, server.requestCount)
    }

    @Test fun `la sesión solo acompaña a las portadas del buscador`() = runBlocking {
        finder.check().getOrThrow()
        val cover = Request.Builder().url(server.url("/portada/812")).build()
        val other = Request.Builder().url("https://otro.invalid/portada/812").build()
        assertEquals("sesion=s1", finder.authorizeImage(cover).header("Cookie"))
        assertEquals(null, finder.authorizeImage(other).header("Cookie"))
    }

    private companion object {
        fun page(body: String) = """<!doctype html><html lang="es"><head><meta charset="utf-8"><title>Manga</title></head><body>
<header class="barra"><nav class="nav"><a href="/" class="">Inicio</a><a href="/trabajo" class="">Trabajo<span class="punto" title="En marcha"></span></a></nav></header>
<main>$body</main></body></html>"""

        val NOTHING_SEARCHED = page("""<div class="tarjeta">No hay ninguna búsqueda. <a href="/">Volver</a></div>""")
        val NO_JOB = page("""<div class="tarjeta">No hay ningún trabajo todavía. <a href="/">Volver</a></div>""")

        val SEARCHING_WORKS = page(
            """<section class="tarjeta" data-busqueda="obras"><h1>🔎 Buscando «demon slayer»</h1>
<div class="estado-t"><span class="giro"></span> <b>Mirando qué obras hay…</b> <span class="chip">5 s</span></div>
<pre data-final>AniList pide esperar 9 segundos…
</pre></section>""",
        )

        val WORKS = page(
            """<section class="tarjeta" data-busqueda="obras"><h1>🔎 «demon slayer» <span class="cont">2</span></h1>
<p class="pista">Di cuál es y el programa busca sus capítulos.</p><div class="cands"><div class="cand tienes" data-obra="{&quot;id&quot;: &quot;al87216&quot;, &quot;titulo&quot;: &quot;Kimetsu no Yaiba&quot;, &quot;tipo&quot;: &quot;Manga&quot;, &quot;año&quot;: 2016, &quot;autor&quot;: &quot;Koyoharu Gotouge&quot;, &quot;estado&quot;: &quot;terminada&quot;, &quot;capitulos&quot;: 207, &quot;adultos&quot;: false, &quot;otro&quot;: &quot;Demon Slayer&quot;, &quot;portada&quot;: true, &quot;tienes&quot;: &quot;Demon Slayer: Kimetsu no Yaiba&quot;}"><img class="portada" src="/portada/al87216" loading="lazy" alt=""><div class="info"><div class="fuente">Kimetsu no Yaiba</div><div class="otro">Demon Slayer</div>
<form method="post" action="/anadir_obra"><input type="hidden" name="obra" value="al87216"><input type="hidden" name="nombre" value="Kimetsu no Yaiba"><button type="submit">Ampliar</button></form></div></div>
<div class="cand" data-obra="{&quot;id&quot;: &quot;mu9&quot;, &quot;titulo&quot;: &quot;Kimetsu &amp; \&quot;compañía\&quot;&quot;, &quot;tipo&quot;: &quot;Manga&quot;, &quot;año&quot;: null, &quot;autor&quot;: &quot;&quot;, &quot;estado&quot;: &quot;en curso&quot;, &quot;capitulos&quot;: null, &quot;adultos&quot;: false, &quot;otro&quot;: &quot;&quot;, &quot;portada&quot;: false, &quot;tienes&quot;: &quot;&quot;}"><div class="sinportada">📕</div></div></div>
<form method="post" action="/anadir"><input type="hidden" name="titulo" value="demon slayer"><input type="hidden" name="modo" value="elegir"></form></section>""",
        )

        val NO_WORKS = page(
            """<section class="tarjeta" data-busqueda="obras"><h1>🔎 «xyz» <span class="cont">0</span></h1>
<div class="aviso mal">No se conoce ninguna obra que se llame así.</div></section>""",
        )

        val SEARCHING = page(
            """<section class="tarjeta"><h1>🔎 Buscando «Frieren»</h1>
<div class="estado-t"><span class="giro"></span> <b>Preguntando a las fuentes…</b> <span class="chip">35 s</span>
<span class="pista" style="margin:0">suele tardar entre 20 y 70 s</span></div>
<pre data-final>Buscando «Frieren» en 14 fuentes en español…
Contando los capítulos de 2 fichas…
</pre></section>""",
        )

        val CANDIDATES = page(
            """<section class="tarjeta"><h1>🔎 Candidatos para «Frieren» <span class="cont">2</span></h1>
<div class="aviso ok">📚 Ya tienes «Sousou no Frieren». Si eliges una ficha de esa obra, se añade como fuente más.</div>
<p class="pista" style="margin:0 0 14px">Pulsa «Elegir» en la ficha que quieras (las de <span class="chip es">España</span> siguen teniendo prioridad).</p>
<div class="cands"><div class="obra">Sousou no Frieren</div>
<div class="cand tienes"><img src="/portada/812" alt="" loading="lazy"><div class="info"><div class="fuente">MangaDex</div>
<div style="display:flex;gap:4px;flex-wrap:wrap"><span class="chip es">España</span><span class="chip">140 cap.</span></div><div class="sub">Sousou no Frieren</div>
<form method="post" action="/elegir"><input type="hidden" name="titulo" value="Frieren"><input type="hidden" name="id" value="812"><input type="hidden" name="nombre" value="Sousou no Frieren"><button type="submit">Elegir</button></form></div></div>
<div class="obra">Frieren &amp; Friends</div>
<div class="cand"><div class="sinportada">📕</div><div class="info"><div class="fuente">TuManga</div>
<div style="display:flex;gap:4px;flex-wrap:wrap"><span class="chip">Latinoamérica</span><span class="chip">3 cap.</span></div><div class="sub">Frieren &amp; Friends</div>
<form method="post" action="/elegir"><input type="hidden" name="titulo" value="Frieren"><input type="hidden" name="id" value="977"><input type="hidden" name="nombre" value="Frieren &amp; Friends"><button type="submit">Elegir</button></form></div></div></div>
<form method="post" action="/anadir" style="margin-top:20px"><input type="hidden" name="titulo" value="Frieren"><input type="hidden" name="modo" value="auto"></form></section>""",
        )

        val NOTHING_FOUND = page(
            """<section class="tarjeta"><h1>🔎 Candidatos para «asdf» <span class="cont">0</span></h1>
<div class="aviso mal">No se ha encontrado nada con capítulos disponibles.</div><pre data-final>Buscando «asdf»…</pre></section>""",
        )

        fun job(status: String, log: String, queue: String = "") = page(
            """$queue<section class="tarjeta"><h1>Añadir (elegido): Frieren &amp; Friends</h1>
<div class="estado-t">$status<a href="/" style="margin-left:auto">← Volver</a></div>
<pre data-final>$log</pre></section>""",
        )

        val JOB_RUNNING = job(
            """<span class="giro"></span> <b>En marcha</b> <span class="chip">1 min 5 s</span>""",
            "Elegido por ti: «Frieren &amp; Friends» [TuManga]\n\nProbando que las imágenes se descargan de verdad…\n",
            queue = """<section class="tarjeta"><h2>⏳ En cola <span class="cont">1</span></h2><ul class="cola"><li><span>1. Añadir: Berserk</span></li></ul></section>""",
        )
        val JOB_DONE = job("""<span class="chip ok">✓ Terminado</span>""", "En cola: 3 capítulos.")
        val JOB_FAILED = job("""<span class="chip" style="color:var(--mal)">✗ Terminado con error</span>""", "No se puede descargar de ninguna fuente")
    }
}
