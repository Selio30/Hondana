package dev.hondana.app

import dev.hondana.app.data.Backups
import dev.hondana.app.data.DownloadMover
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.ImageCache
import dev.hondana.app.data.LibraryRepository
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.cover
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LibraryUpdates
import dev.hondana.app.data.LocalFolder
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.di.appModule
import dev.hondana.app.widget.ContinueWidget
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import dev.hondana.app.data.MangaFinder
import dev.hondana.app.data.AppUpdater
import dev.hondana.app.data.CrashReports
import kotlinx.coroutines.flow.combine

class HondanaApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        if (getProcessName().endsWith(CrashActivity.PROCESS)) return // solo enseña el informe de un fallo
        CrashReports(this).install()
        startKoin {
            androidContext(this@HondanaApp)
            modules(appModule)
        }
        // Versiones anteriores guardaban API key y contraseña en claro: se cifran una sola vez.
        get<CoroutineScope>().launch { runCatchingCancellable { get<SettingsRepository>().encryptLegacySecrets() }
            runCatchingCancellable { get<DownloadRepository>().deleteReadIfEnabled() } }
        // Hasta la 0.7.1 la dirección de las portadas de Kavita se guardaba con la API key dentro.
        get<CoroutineScope>().launch { runCatchingCancellable { get<HondanaDatabase>().seriesDao().removeCoverKeys() } }
        // El seguimiento propio coge lo que digan los servicios de las series ya vinculadas, una sola vez.
        get<CoroutineScope>().launch { runCatchingCancellable { get<TrackRepository>().adoptPending() } }
        // Comprobación periódica de capítulos nuevos: se reprograma al cambiar sus ajustes.
        get<CoroutineScope>().launch {
            get<SettingsRepository>().updates.distinctUntilChanged().collect { get<LibraryUpdates>().schedule(it) }
        }
        // Versión nueva de la app, como mucho una vez al día. La de pruebas es otra app: lo publicado no se puede instalar encima.
        if (!BuildConfig.DEBUG) get<AppUpdater>().checkDaily()
        // Copias de seguridad automáticas programadas.
        get<CoroutineScope>().launch {
            get<SettingsRepository>().autoBackup.distinctUntilChanged().collect { get<Backups>().schedule(it) }
        }
        // Carpeta «Hondana»: al abrir la app y en cuanto se da el permiso.
        get<CoroutineScope>().launch {
            get<HondanaFolder>().access.filter { it }.collect {
                runCatchingCancellable { get<DownloadMover>().start() }
                runCatchingCancellable { get<Backups>().saveFirst() }
            }
        }
        // «Solo wifi» se aplica también a lo que ya está en la cola.
        get<CoroutineScope>().launch {
            get<SettingsRepository>().downloads.map { it.onlyWifi }.distinctUntilChanged().drop(1).collect {
                runCatchingCancellable { get<DownloadRepository>().restart() }
            }
        }
        // Series de Suwayomi en la biblioteca: al arrancar se aplica el ajuste; al cambiarlo se refresca
        // (volver a mostrarlas necesita saber cuáles siguen en Suwayomi).
        get<CoroutineScope>().launch {
            var first = true
            get<SettingsRepository>().library.map { it.suwayomi }.distinctUntilChanged().collect {
                val library = get<LibraryRepository>()
                runCatchingCancellable { if (first) library.applySourceVisibility() else library.refresh() }
                first = false
            }
        }
        // Carpeta vigilada: importa lo nuevo al abrir la app.
        get<CoroutineScope>().launch { runCatchingCancellable { get<LocalFolder>().scan() } }
        // Los widgets se repintan cada vez que cambia lo último leído o hay capítulos nuevos.
        get<CoroutineScope>().launch {
            val library = get<LibraryRepository>()
            combine(library.observeContinueReading(ContinueWidget.MAX_SERIES), library.observeNews(ContinueWidget.MAX_SERIES)) { reading, news ->
                (reading.map { it to 0 } + news.map { it.series to it.news }).map { (s, count) -> listOf(s.id, s.title, s.cover, count) }
            }
                .distinctUntilChanged()
                .collect { ContinueWidget.refresh(this@HondanaApp) }
        }
    }

    /** Coil usa el mismo OkHttp y añade la autenticación de la fuente a la que pertenece cada imagen. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val sources: SourceManager = get()
        val finder: MangaFinder = get()
        val client = get<OkHttpClient>().newBuilder()
            .addInterceptor { chain -> chain.proceed(finder.authorizeImage(sources.authorizeImage(chain.request()))) }
            .build()
        return ImageLoader.Builder(context)
            .components {
                add(dev.hondana.app.data.PdfPageFetcher.Factory())
                add(OkHttpNetworkFetcherFactory(callFactory = { client }))
            }
            .diskCache { get<ImageCache>() }
            .build()
    }
}
