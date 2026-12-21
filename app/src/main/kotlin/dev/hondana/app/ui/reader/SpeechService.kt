package dev.hondana.app.ui.reader

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.hondana.app.MainActivity

/**
 * Servicio de reproducción de la lectura en voz alta. Con él la voz sigue sonando con la pantalla
 * apagada o la app en segundo plano, y aparecen los controles en la notificación y la pantalla de
 * bloqueo. El reproductor lo pone [BookSpeech] (el navegador TTS de Readium visto como Player).
 */
class SpeechService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = current ?: run { stopSelf(); return }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
        instance = this
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Si se cierra la app desde recientes, se para la lectura.
        session?.player?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private var current: Player? = null
        private var instance: SpeechService? = null
        private var controller: ListenableFuture<MediaController>? = null

        /** Publica el reproductor y arranca el servicio (conectando un MediaController). */
        fun start(context: Context, player: Player) {
            stop()
            current = player
            val token = SessionToken(context, ComponentName(context, SpeechService::class.java))
            controller = MediaController.Builder(context, token).buildAsync()
        }

        /** Quita la notificación y para el servicio. */
        fun stop() {
            controller?.let(MediaController::releaseFuture)
            controller = null
            current = null
            instance?.let { service ->
                service.session?.release()
                service.session = null
                service.stopSelf()
            }
        }
    }
}
