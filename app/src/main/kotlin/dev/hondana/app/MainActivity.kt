package dev.hondana.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dev.hondana.app.data.MalLoginCoordinator
import dev.hondana.app.ui.HondanaNavHost
import dev.hondana.app.ui.reader.VolumeKeys
import dev.hondana.app.ui.theme.HondanaTheme
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {

    private val malLogin: MalLoginCoordinator by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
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
        val uri = intent?.data ?: return
        if (uri.scheme == "hondana" && uri.host == "mal-auth") {
            val code = uri.getQueryParameter("code") ?: return
            val state = uri.getQueryParameter("state")
            lifecycleScope.launch { malLogin.complete(code, state) }
        }
    }
}
