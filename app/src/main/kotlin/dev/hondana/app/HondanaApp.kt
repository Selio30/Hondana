package dev.hondana.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.di.appModule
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
        get<CoroutineScope>().launch { runCatching { get<SettingsRepository>().encryptLegacySecrets() }
            runCatching { get<DownloadRepository>().deleteReadIfEnabled() } }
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
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .build()
    }
}
