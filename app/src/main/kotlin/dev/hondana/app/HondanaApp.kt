package dev.hondana.app

import dev.hondana.app.data.LibraryRepository
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.cover
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.hondana.app.data.AutoBackup
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LibraryUpdates
import dev.hondana.app.data.LocalFolder
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.di.appModule
import dev.hondana.app.widget.ContinueWidget
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class HondanaApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@HondanaApp)
            modules(appModule)
        }
        // Versiones anteriores guardaban API key y contraseña en claro: se cifran una sola vez.
        get<CoroutineScope>().launch { runCatchingCancellable { get<SettingsRepository>().encryptLegacySecrets() }
            runCatchingCancellable { get<DownloadRepository>().deleteReadIfEnabled() } }
        // Comprobación periódica de capítulos nuevos: se reprograma al cambiar sus ajustes.
        get<CoroutineScope>().launch {
            get<SettingsRepository>().updates.distinctUntilChanged().collect { get<LibraryUpdates>().schedule(it) }
        }
        // Copias de seguridad automáticas programadas.
        get<CoroutineScope>().launch {
            get<SettingsRepository>().autoBackup.distinctUntilChanged().collect { get<AutoBackup>().schedule(it) }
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
        // El widget "Seguir leyendo" se repinta cada vez que cambia lo último leído.
        get<CoroutineScope>().launch {
            get<HondanaDatabase>().seriesDao().observeContinueReading(limit = 3)
                .map { list -> list.map { Triple(it.id, it.title, it.cover) } }
                .distinctUntilChanged()
                .collect { ContinueWidget.refresh(this@HondanaApp) }
        }
    }

    /** Coil usa el mismo OkHttp y añade la autenticación de la fuente a la que pertenece cada imagen. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val sources: SourceManager = get()
        val client = get<OkHttpClient>().newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                val headers = sources.imageHeadersFor(request.url.toString())
                chain.proceed(
                    request.newBuilder().apply { headers.forEach { (k, v) -> header(k, v) } }.build(),
                )
            }
            .build()
        return ImageLoader.Builder(context)
            .components {
                add(dev.hondana.app.data.PdfPageFetcher.Factory())
                add(OkHttpNetworkFetcherFactory(callFactory = { client }))
            }
            .build()
    }
}
