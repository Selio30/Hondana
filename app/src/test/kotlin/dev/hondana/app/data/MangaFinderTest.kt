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
    private var searchPage = NOTHING_SEARCHED
    private var jobPage = NO_JOB
    private val orders = mutableListOf<String>()

    private val service = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val loggedIn = validSession.isNotEmpty() && request.getHeader("Cookie") == "sesion=$validSession"
            val body = request.body.readUtf8()
            return when {
                request.path == "/login" -> if (body != "username=sergio&password=buena") MockResponse().setResponseCode(401).setBody("login")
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
                    MockResponse().setResponseCode(303).addHeader("Location", "/trabajo")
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
        settings.save(ServerSettings(finderUrl = server.url("/").toString(), finderUser = "sergio", finderPassword = password))
    }

    @After fun tearDown() {
        server.shutdown()
        runBlocking { settings.save(ServerSettings()) }
    }

    @Test fun `busca, enseña cómo va y lee los candidatos`() = runBlocking {
        assertEquals(FinderSearch.None, finder.search())
        finder.startSearch("Frieren", onlySpain = false)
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
        finder.startSearch("asdf", onlySpain = false)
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
        finder.startSearch("Frieren", onlySpain = true)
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
