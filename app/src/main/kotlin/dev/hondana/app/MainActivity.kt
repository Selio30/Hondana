package dev.hondana.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import android.widget.Toast
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.LibraryUpdates
import dev.hondana.app.ui.HomeTab
import dev.hondana.app.ui.OpenRequests
import dev.hondana.app.widget.ContinueWidget
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.app.data.MalLoginCoordinator
import dev.hondana.app.data.userMessage
import dev.hondana.app.ui.HondanaNavHost
import dev.hondana.app.ui.reader.BookFragmentFactory
import dev.hondana.app.ui.reader.VolumeKeys
import dev.hondana.app.ui.theme.HondanaTheme
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** FragmentActivity: el lector EPUB (Readium) es un Fragment incrustado en Compose. */
class MainActivity : FragmentActivity() {

    private val malLogin: MalLoginCoordinator by inject()
    private val local: LocalLibrary by inject()
    private val db: HondanaDatabase by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Antes de super.onCreate: Android recrea aquí los fragmentos guardados.
        supportFragmentManager.fragmentFactory = BookFragmentFactory
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            HondanaTheme { HondanaNavHost() }
        }
    }

    /** Teclas de volumen para pasar página en el lector (solo mientras está abierto). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> 0
        }
        if (direction != 0 && VolumeKeys.enabled) {
            if (event.action == KeyEvent.ACTION_DOWN) VolumeKeys.emit(direction)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Recoge la redirección OAuth hondana://mal-auth?code=…&state=… */
    private fun handleIntent(intent: Intent?) {
        if (intent?.action == LibraryUpdates.ACTION_OPEN_UPDATES) {
            intent.action = null
            OpenRequests.tab.value = HomeTab.UPDATES
            return
        }
        if (intent?.action == ContinueWidget.ACTION_CONTINUE) {
            val seriesId = intent.getLongExtra(ContinueWidget.EXTRA_SERIES_ID, -1)
            intent.action = null
            if (seriesId >= 0) lifecycleScope.launch { OpenRequests.continueSeries(db, seriesId) }
            return
        }
        val uri = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW && uri.scheme == "content") {
            // "Abrir con Hondana": se añade a la biblioteca.
            intent.data = null
            lifecycleScope.launch {
                val message = runCatching { local.import(uri) }
                    .fold({ "Añadido a la biblioteca" }, { it.userMessage("No se pudo importar") })
                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            }
            return
        }
        if (uri.scheme == "hondana" && uri.host == "mal-auth") {
            val code = uri.getQueryParameter("code") ?: return
            val state = uri.getQueryParameter("state")
            lifecycleScope.launch { malLogin.complete(code, state) }
        }
    }
}
