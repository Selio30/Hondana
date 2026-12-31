package dev.hondana.app

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import dev.hondana.app.data.AppMessages
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.LibraryRepository
import dev.hondana.app.data.SeriesRepository
import dev.hondana.core.model.runCatchingCancellable
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.AppLock
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.DownloadNotices
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.ProgressRepository
import dev.hondana.app.data.SecurityPrefs
import dev.hondana.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import dev.hondana.app.ui.LockScreen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import android.widget.Toast
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.LibraryUpdates
import dev.hondana.app.ui.HomeTab
import dev.hondana.app.ui.OpenRequests
import dev.hondana.app.widget.ContinueWidget
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.app.data.MalLoginCoordinator
import dev.hondana.app.data.AniListLoginCoordinator
import dev.hondana.app.data.userMessage
import dev.hondana.app.ui.HondanaNavHost
import dev.hondana.app.ui.reader.BookFragmentFactory
import dev.hondana.app.ui.reader.VolumeKeys
import dev.hondana.app.ui.theme.HondanaTheme
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import dev.hondana.app.data.Shared
import dev.hondana.app.data.SharedText
import dev.hondana.app.ui.FinderRoute
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.hondana.app.data.CrashReports

/** FragmentActivity: el lector EPUB (Readium) es un Fragment incrustado en Compose. */
class MainActivity : FragmentActivity() {

    private val malLogin: MalLoginCoordinator by inject()
    private val aniListLogin: AniListLoginCoordinator by inject()
    private val local: LocalLibrary by inject()
    private val db: HondanaDatabase by inject()
    private val library: LibraryRepository by inject()
    private val sharedText: SharedText by inject()
    private val settings: SettingsRepository by inject()
    private val progress: ProgressRepository by inject()
    private val downloads: DownloadRepository by inject()
    private val folder: HondanaFolder by inject()
    private val series: SeriesRepository by inject()
    private val messages: AppMessages by inject()
    private val appScope: CoroutineScope by inject()
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var security = SecurityPrefs()

    /**
     * Si Android cerró la app con un libro abierto, al volver recrea el lector de Readium, pero sin libro:
     * no puede funcionar y acababa cerrando la app. La pantalla crea el suyo en cuanto abre el libro.
     */
    private fun removeRestoredReaders() {
        val readers = supportFragmentManager.fragments.filterIsInstance<EpubNavigatorFragment>()
        if (readers.isNotEmpty()) supportFragmentManager.commitNow { readers.forEach(::remove) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Antes de super.onCreate: Android recrea aquí los fragmentos guardados.
        supportFragmentManager.fragmentFactory = BookFragmentFactory
        super.onCreate(savedInstanceState)
        removeRestoredReaders()
        enableEdgeToEdge()
        // Al girar el móvil, o si Android cerró la app y la recrea o se vuelve a ella desde las recientes, llega otra vez lo que ya se
        // atendió: se importaría de nuevo el mismo archivo.
        val request = intent?.takeIf { savedInstanceState == null && it.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }
        val hasDeepLink = request?.data != null || request?.action in setOf(
            LibraryUpdates.ACTION_OPEN_UPDATES, DownloadNotices.ACTION_OPEN_DOWNLOADS, DownloadNotices.ACTION_RESUME_DOWNLOADS,
            ContinueWidget.ACTION_CONTINUE, Intent.ACTION_SEND,
        )
        handleIntent(request)
        lifecycleScope.launch {
            settings.security.collect { prefs ->
                security = prefs
                // Sin capturas ni vista previa en recientes mientras el bloqueo esté activo.
                if (prefs.lock && prefs.hideInRecents) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (AppLock.locked.value == null || !prefs.lock) AppLock.locked.value = prefs.lock
            }
        }
        lifecycleScope.launch {
            settings.app.collect { progress.incognito = it.incognito }
        }
        lifecycleScope.launch { askNotificationsOnFirstDownload() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { messages.messages.collect { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() } }
        }
        if (savedInstanceState == null && !hasDeepLink) {
            lifecycleScope.launch {
                if (settings.app.first().openLastOnStart) {
                    library.observeContinueReading(1).first().firstOrNull()?.let { latest ->
                        OpenRequests.continueSeries(db, latest.id, series::catchUp)
                    }
                }
            }
        }
        setContent {
            val appPrefs by settings.app.collectAsStateWithLifecycle(initialValue = AppPrefs())
            HondanaTheme(appPrefs) {
                val locked by AppLock.locked.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize()) {
                    HondanaNavHost()
                    PendingCrash()
                    when (locked) {
                        true -> LockScreen(onUnlocked = AppLock::unlocked)
                        null -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                        false -> Unit
                    }
                }
            }
        }
    }

    /** Teclas de volumen para pasar página en el lector (solo mientras está abierto). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val direction = volumeDirection(keyCode)
        if (direction != 0 && VolumeKeys.enabled) {
            VolumeKeys.emit(direction)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Se consume también la tecla al soltarla, para que el sistema no cambie el volumen. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (volumeDirection(keyCode) != 0 && VolumeKeys.enabled) true else super.onKeyUp(keyCode, event)

    private fun volumeDirection(keyCode: Int) = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_DOWN -> 1
        KeyEvent.KEYCODE_VOLUME_UP -> -1
        else -> 0
    }

    override fun onStart() {
        super.onStart()
        if (AppLock.shouldLock(security, SystemClock.elapsedRealtime())) AppLock.locked.value = true
    }

    /** Android solo deja arrancar las descargas con la app a la vista: aquí ya lo está. */
    override fun onResume() {
        super.onResume()
        folder.refresh() // al volver de los ajustes de Android puede haber cambiado el permiso
        lifecycleScope.launch { runCatchingCancellable { downloads.resume() } }
        lifecycleScope.launch { runCatchingCancellable { progress.resume() } }
    }

    /** El progreso de las descargas se ve en un aviso: el permiso se pide una vez, con la primera descarga. */
    private suspend fun askNotificationsOnFirstDownload() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return
        downloads.observeStates().first { it.isNotEmpty() }
        withStarted { }
        if (settings.claimNotificationRequest()) askNotifications.launch(permission)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.onBackground(SystemClock.elapsedRealtime())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Recoge la redirección OAuth hondana://mal-auth?code=…&state=… */
    /** Lo que se ha compartido desde otra app: su ficha si ya está en la biblioteca o, si no, el buscador. */
    private fun openShared(shared: Shared) = when (shared) {
        is Shared.InLibrary -> OpenRequests.series.value = shared.seriesId
        is Shared.Find -> {
            if (shared.title.isEmpty()) Toast.makeText(this, R.string.el_enlace_no_dice_el_titulo, Toast.LENGTH_LONG).show()
            OpenRequests.find.value = FinderRoute(shared.title, novel = shared.novel, search = shared.sure)
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == LibraryUpdates.ACTION_OPEN_UPDATES) {
            intent.action = null
            OpenRequests.tab.value = HomeTab.UPDATES
            return
        }
        if (intent?.action == DownloadNotices.ACTION_OPEN_DOWNLOADS) {
            intent.action = null
            OpenRequests.downloads.value = true
            return
        }
        if (intent?.action == DownloadNotices.ACTION_RESUME_DOWNLOADS) {
            intent.action = null
            OpenRequests.downloads.value = true
            lifecycleScope.launch { withResumed { }; runCatchingCancellable { downloads.setPaused(false) } }
            return
        }
        if (intent?.action == ContinueWidget.ACTION_CONTINUE) {
            val seriesId = intent.getLongExtra(ContinueWidget.EXTRA_SERIES_ID, -1)
            intent.action = null
            // Sin capítulos por los que seguir se abre la ficha, que los carga: tocar el widget siempre lleva a esa serie.
            if (seriesId >= 0) lifecycleScope.launch { if (!OpenRequests.continueSeries(db, seriesId, series::catchUp)) OpenRequests.series.value = seriesId }
            return
        }
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            intent.action = null
            lifecycleScope.launch { openShared(sharedText.resolve(text, subject)) }
            return
        }
        val uri = intent?.data ?: return
        intent.data = null
        if (intent.action == Intent.ACTION_VIEW && uri.scheme == "content") {
            // "Abrir con Hondana": se añade a la biblioteca, aunque mientras tanto se gire el móvil.
            appScope.launch {
                messages.show("Importando…")
                messages.show(runCatchingCancellable { local.import(uri) }.fold({ if (it.isNew) "Añadido a la biblioteca" else "Ya estaba en la biblioteca" }, { it.userMessage("No se pudo importar") }))
            }
            return
        }
        if (uri.scheme == "hondana" && uri.host == "mal-auth") {
            val code = uri.getQueryParameter("code") ?: return
            val state = uri.getQueryParameter("state")
            lifecycleScope.launch { malLogin.complete(code, state) }
        }
        if (uri.scheme == "hondana" && uri.host == "anilist-auth") {
            lifecycleScope.launch { aniListLogin.complete(uri) }
        }
    }
}

/** La app falló sin estar a la vista (al buscar capítulos nuevos, por ejemplo): se cuenta al volver a abrirla. */
@Composable
private fun PendingCrash() {
    val context = LocalContext.current
    val reports = remember { CrashReports(context.applicationContext) }
    var show by remember { mutableStateOf(reports.pending() != null) }
    if (!show) return
    fun close() {
        reports.markSeen()
        show = false
    }
    AlertDialog(
        onDismissRequest = ::close,
        icon = { Icon(Icons.Default.BugReport, null) },
        title = { Text(stringResource(R.string.hondana_se_ha_cerrado)) },
        text = { Text(stringResource(R.string.puedes_compartir_el_informe)) },
        confirmButton = { TextButton(onClick = { close(); context.startActivity(reports.shareIntent()) }) { Text(stringResource(R.string.compartir_informe)) } },
        dismissButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.cerrar)) } },
    )
}
