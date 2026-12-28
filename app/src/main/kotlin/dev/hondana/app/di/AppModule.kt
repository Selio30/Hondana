package dev.hondana.app.di

import android.content.ContentResolver
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import dev.hondana.app.BuildConfig
import dev.hondana.app.data.AppMessages
import dev.hondana.app.data.BookRepository
import dev.hondana.app.data.Caches
import dev.hondana.app.data.CoverLoader
import dev.hondana.app.data.DataStoreMalTokenStore
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.Covers
import dev.hondana.app.data.HiddenSeries
import dev.hondana.app.data.ImageCache
import dev.hondana.app.data.LibraryUpdates
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.LocalFolder
import dev.hondana.app.data.ProgressSync
import dev.hondana.app.data.ReadingTracker
import dev.hondana.app.data.Backups
import dev.hondana.app.data.Backup
import dev.hondana.app.data.SyncJobs
import dev.hondana.app.ui.feed.HistoryViewModel
import dev.hondana.app.ui.feed.QuotesViewModel
import dev.hondana.app.ui.stats.StatsViewModel
import dev.hondana.app.ui.feed.UpdatesViewModel
import dev.hondana.app.data.KeystoreSecretCipher
import dev.hondana.app.data.SecretCipher
import dev.hondana.app.data.LibraryRepository
import dev.hondana.app.data.ProgressRepository
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.SyncScheduler
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.data.AniListLoginCoordinator
import dev.hondana.app.data.DataStoreAniListTokenStore
import dev.hondana.tracker.anilist.AniListTokenStore
import dev.hondana.tracker.anilist.AniListTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import dev.hondana.app.data.MalLoginCoordinator
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.VolumeCovers
import dev.hondana.app.data.CoverUpdates
import dev.hondana.app.data.MangaDex
import dev.hondana.app.data.TrackAdoption
import dev.hondana.app.data.VolumeCatalog
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import dev.hondana.app.ui.library.LibraryViewModel
import dev.hondana.app.ui.reader.BookReaderViewModel
import dev.hondana.app.ui.reader.ReaderViewModel
import dev.hondana.app.ui.series.SeriesViewModel
import dev.hondana.app.ui.settings.SettingsViewModel
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.network.HttpClients
import dev.hondana.tracker.mal.MalOAuth
import dev.hondana.tracker.mal.MalTokenStore
import dev.hondana.tracker.mal.MalTracker
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import dev.hondana.app.data.ChapterDownloader
import dev.hondana.app.data.DownloadMover
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.MoveDownloadsWorker
import dev.hondana.app.data.DownloadJobs
import dev.hondana.app.data.DownloadNotices
import dev.hondana.app.data.DownloadRunner
import dev.hondana.app.data.DownloadStarter
import dev.hondana.app.data.isServerDown
import kotlinx.coroutines.flow.first
import dev.hondana.app.data.MangaFinder
import dev.hondana.app.data.NaturalVoices
import dev.hondana.app.speech.SpeechLanguage
import dev.hondana.app.ui.finder.FinderViewModel
import dev.hondana.app.ui.downloads.ServerDownloadsViewModel
import dev.hondana.source.api.ServerDownloadsSource
import dev.hondana.app.data.LibraryLinker
import dev.hondana.app.ui.link.LinkLibraryViewModel
import dev.hondana.tracker.anilist.AniListCatalog
import dev.hondana.app.data.SharedText
import dev.hondana.tracker.anilist.Catalog
import dev.hondana.app.data.AppUpdater
import dev.hondana.app.data.DataStoreMangaUpdatesTokenStore
import dev.hondana.app.data.OwnTracking
import dev.hondana.app.data.Registry
import dev.hondana.tracker.mangaupdates.MangaUpdatesTokenStore
import dev.hondana.tracker.mangaupdates.MangaUpdatesTracker

const val MAL_REDIRECT_URI = "hondana://mal-auth"
private const val USER_AGENT = "Hondana/${BuildConfig.VERSION_NAME} (Android)"

/** Para guardar una portada en el móvil no hace falta abrirla a su tamaño. */
private const val PRELOAD_PX = 64

val appModule = module {
    single { HttpClients.base(debug = BuildConfig.DEBUG) }
    single {
        Room.databaseBuilder(androidContext(), HondanaDatabase::class.java, "hondana.db").build()
    }
    single<SecretCipher> { KeystoreSecretCipher() }
    single { SettingsRepository(androidContext(), get()) }
    single { SourceManager(get(), get()) }
    /** Ámbito de aplicación para trabajo que debe sobrevivir a una pantalla (p. ej. guardar progreso al salir). */
    single { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single { AppMessages() }
    single<SyncScheduler> { SyncJobs(androidContext()) }
    single { ProgressSync(get(), get(), get(), get()) }
    single {
        val context = androidContext()
        CoverLoader { url ->
            val images = SingletonImageLoader.get(context)
            withContext(Dispatchers.IO) { images.diskCache?.openSnapshot(url)?.use { true } }
                ?: (images.execute(ImageRequest.Builder(context).data(url).size(PRELOAD_PX).memoryCachePolicy(CachePolicy.DISABLED).build()) is SuccessResult)
        }
    }
    single { VolumeCovers(get(), get(), get(), get()) }
    single { VolumeCatalog(get(), get(), MangaDex(get(), userAgent = USER_AGENT)) }
    single { CoverUpdates(get(), get(), get(), get(), get(), get()) }
    single { TrackAdoption(get(), get(), markRead = { get<SeriesRepository>().setRead(it, read = true, dated = false) }) }
    single { Registry(get(), get(), get()) }
    single { OwnTracking(get(), get(), get()) }
    single { ProgressRepository(get(), get(), get(), get(), get(), get()) }
    single { LibraryRepository(get(), get(), get(), get(), get()) }
    single { HiddenSeries(get(), get()) }
    single { SeriesRepository(get(), get(), get(), get(), get(), get()) }
    single { BookRepository(androidContext(), get(), get()) }
    single { ImageCache(androidContext()) }
    single { Caches(androidContext(), get(), get()) }
    single { LocalLibrary(androidContext(), get(), get(), get(), get(), get()) }
    single { Covers(androidContext(), get()) }
    single { LibraryUpdates(androidContext(), get(), get(), get(), get()) }
    single { LocalFolder(androidContext(), get()) }
    single { ReadingTracker(get<HondanaDatabase>().readingLogDao(), get()) }
    single { Backup(androidContext(), get(), get()) }
    single { Backups(androidContext(), get(), get(), get()) }
    single { MangaFinder(get(), get()) }
    single<ContentResolver> { androidContext().contentResolver }
    single { HondanaFolder(androidContext()) }
    single { ChapterDownloader(get(), get(), get(), get(), get()) }
    single {
        val context = androidContext()
        DownloadMover(get(), get(), get(), enqueue = { MoveDownloadsWorker.enqueue(context) })
    }
    single {
        val settings = get<SettingsRepository>()
        val sources = get<SourceManager>()
        val downloader = get<ChapterDownloader>()
        DownloadRunner(
            queue = get<HondanaDatabase>().downloadQueueDao(),
            maxConcurrent = { settings.downloads.first().maxConcurrent },
            isPaused = { settings.downloadsPaused.first() },
            isServerDown = { sources.await(it)?.ping()?.exceptionOrNull()?.isServerDown() == true },
            download = downloader::download,
        )
    }
    single { DownloadNotices(androidContext()) }
    single<DownloadStarter> { DownloadJobs(androidContext(), get(), get()) }
    single { DownloadRepository(get(), get(), get(), get(), get(), get()) }

    single<MalTokenStore> { DataStoreMalTokenStore(androidContext(), get()) }
    single { MalOAuth(BuildConfig.MAL_CLIENT_ID, MAL_REDIRECT_URI, get()) }
    single { MalTracker(get(), get(), get()) }
    single { MalLoginCoordinator(get(), get(), get()) }
    single<AniListTokenStore> { DataStoreAniListTokenStore(androidContext(), get()) }
    single { AniListTracker(get(), get()) }
    single { AniListLoginCoordinator(get(), get()) }
    single<MangaUpdatesTokenStore> { DataStoreMangaUpdatesTokenStore(androidContext(), get()) }
    single { MangaUpdatesTracker(get(), get(), userAgent = USER_AGENT) }
    single { TrackRepository(get(), listOf(get<MalTracker>(), get<AniListTracker>(), get<MangaUpdatesTracker>()), get()) }
    single<Catalog> { AniListCatalog(get()) }
    single { LibraryLinker(get(), get(), get(), load = get<SeriesRepository>()::refresh) }
    single { SharedText(get(), get()) }
    single {
        val settings = get<SettingsRepository>()
        val messages = get<AppMessages>()
        NaturalVoices(
            androidContext(), get(), get(),
            onReady = {
                // Recién bajadas, leen en todos los idiomas que saben, aunque antes se hubiera elegido una del móvil.
                settings.saveBook(settings.book.first().let { it.copy(ttsVoices = it.ttsVoices - SpeechLanguage.SPOKEN) })
                messages.show("Las voces naturales ya están listas")
            },
            onFailed = { messages.show("Voces naturales: $it") },
        )
    }
    single { AppUpdater(androidContext(), get(), get(), get(), beforeInstall = { get<Backups>().saveAutomatic() }) }

    viewModelOf(::LibraryViewModel)
    viewModelOf(::FinderViewModel)
    viewModelOf(::LinkLibraryViewModel)
    viewModel { ServerDownloadsViewModel { get<SourceManager>().awaitSources().filterIsInstance<ServerDownloadsSource>().firstOrNull() } }
    viewModelOf(::UpdatesViewModel)
    viewModelOf(::HistoryViewModel)
    viewModelOf(::QuotesViewModel)
    viewModelOf(::StatsViewModel)
    // Parámetros de ruta explícitos: varios String no se pueden resolver por tipo.
    viewModel { (seriesId: Long) -> SeriesViewModel(seriesId, get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { (seriesId: Long, chapterId: Long) ->
        // Guarda por qué capítulo se va, por si Android cierra la app mientras no se ve.
        ReaderViewModel(seriesId, chapterId, getOrNull() ?: SavedStateHandle(), get(), get(), get(), get(), get(), get(), get(), get(), get())
    }
    viewModel { (seriesId: Long, chapterId: Long, annotationId: Long, direction: Int) ->
        BookReaderViewModel(seriesId, chapterId, annotationId, direction, get(), get(), get(), get(), get(), get(), get(), get(), get(), androidApplication())
    }
    viewModelOf(::SettingsViewModel)
}
