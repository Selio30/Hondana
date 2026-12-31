package dev.hondana.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable

/** Bloqueo de la app con huella, cara o el PIN del móvil. */
@Serializable
data class SecurityPrefs(
    val lock: Boolean = false,
    /** Segundos en segundo plano antes de volver a pedirlo (0 = siempre). */
    val lockAfterSeconds: Int = 0,
    /** Oculta el contenido en la vista de apps recientes y bloquea capturas. */
    val hideInRecents: Boolean = true,
)

object AppLock {
    /** null = aún sin saber (no se muestra nada), true = bloqueada. */
    val locked = MutableStateFlow<Boolean?>(null)
    private var backgroundAt: Long? = null

    /** [now]: el tiempo desde que se encendió el móvil. Con la hora bastaría con atrasarla para que no se bloqueara. */
    fun onBackground(now: Long) { backgroundAt = now }

    /** Al volver al primer plano: ¿hay que bloquear? */
    fun shouldLock(prefs: SecurityPrefs, now: Long): Boolean {
        if (!prefs.lock) return false
        val since = backgroundAt ?: return false
        return now - since >= prefs.lockAfterSeconds * 1000L
    }

    fun unlocked() {
        locked.value = false
        backgroundAt = null
    }
}
