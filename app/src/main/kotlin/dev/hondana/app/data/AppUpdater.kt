package dev.hondana.app.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import dev.hondana.app.BuildConfig
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.network.HondanaJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Versión publicada en GitHub. [sha256]: huella del APK, si GitHub la da. */
data class AppRelease(val version: String, val notes: String, val size: Long, val assetId: Long, val sha256: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState

    /** Descargada: Android la está instalando o espera la confirmación. */
    data class Installing(val release: AppRelease) : UpdateState
    /**
     * [noAccess]: GitHub no deja ver las versiones, con clave o sin ella. [badKey]: hay una clave guardada y no vale, así que hasta que se
     * cambie no se sabrá si hay versiones nuevas.
     */
    data class Failed(val message: String, val noAccess: Boolean = false, val badKey: Boolean = false) : UpdateState
}

/**
 * Busca, descarga e instala las versiones nuevas de Hondana desde las Releases de su repositorio de GitHub. Si es público no hace falta nada
 * más; si es privado (un fork propio, por ejemplo), una clave de solo lectura, que se guarda cifrada.
 */
class AppUpdater(
    private val context: Context,
    private val client: OkHttpClient,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
    private val endpoint: String = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}",
    private val installed: String = BuildConfig.VERSION_NAME,
    /** Lo que se hace con la versión nueva ya descargada: una copia de seguridad. */
    private val beforeInstall: suspend () -> Unit = {},
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var job: Job? = null

    /** La que ya está descargada y comprobada: si no se confirma la instalación a la primera, no hace falta bajarla otra vez. */
    private var ready: Pair<AppRelease, File>? = null
    private val folder get() = File(context.cacheDir, "update")

    /** Al abrir la app, como mucho una vez al día. Si falla no molesta, salvo que haya una clave guardada y ya no valga. */
    fun checkDaily(now: Long = System.currentTimeMillis()) {
        scope.launch {
            runCatchingCancellable {
                withContext(Dispatchers.IO) { folder.deleteRecursively() } // la que ya se instaló
                if (now - settings.lastUpdateCheck() < DAY_MS) return@launch
                val found = find()
                // Si hay una, hasta que se instale se vuelve a mirar cada vez que se abre la app: si no, al cerrarla se olvidaría.
                if (found == null) settings.saveLastUpdateCheck(now)
                else if (_state.value == UpdateState.Idle) _state.value = UpdateState.Available(found)
            }.onFailure {
                if (it !is GithubAccessException) return@onFailure
                if (!it.withKey) settings.saveLastUpdateCheck(now) // sin clave no va a cambiar de un rato a otro: hasta mañana
                else if (_state.value == UpdateState.Idle) failed(it)
            }
        }
    }

    fun check() = run {
        _state.value = UpdateState.Checking
        _state.value = find()?.let(UpdateState::Available) ?: UpdateState.UpToDate
    }

    fun install(release: AppRelease) = run {
        val apk = ready?.takeIf { (of, file) -> of == release && file.length() == release.size }?.second
            ?: download(release) { _state.value = UpdateState.Downloading(release, it) }.also { ready = release to it }
        _state.value = UpdateState.Installing(release)
        runCatchingCancellable { beforeInstall() } // si no se puede, no es motivo para quedarse sin actualizar
        withContext(Dispatchers.IO) { commit(apk) }
    }

    private fun run(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch { runCatchingCancellable { block() }.onFailure(::failed) }
    }

    private fun failed(error: Throwable) {
        val access = error as? GithubAccessException
        _state.value = UpdateState.Failed(error.userMessage(), noAccess = access != null, badKey = access?.withKey == true)
    }

    internal fun failed(message: String) {
        _state.value = UpdateState.Failed(message)
    }

    /** La última versión publicada, o null si ya es la instalada. */
    internal suspend fun find(): AppRelease? = get("$endpoint/releases/latest", "application/vnd.github+json") { response ->
        val release = HondanaJson.decodeFromString(GithubRelease.serializer(), response.body.string())
        val version = release.tag.removePrefix("v")
        val apk = release.assets.firstOrNull { it.name.endsWith(".apk") }
        if (apk == null || !isNewer(version, installed)) null
        else AppRelease(version, release.notes.orEmpty(), apk.size, apk.id, apk.digest?.removePrefix("sha256:"))
    }

    /** Descarga el APK y comprueba que ha llegado entero. */
    internal suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File =
        get("$endpoint/releases/assets/${release.assetId}", "application/octet-stream") { response ->
            val file = folder.apply { mkdirs() }.resolve("hondana.apk")
            val sha = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { out ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        sha.update(buffer, 0, read)
                        done += read
                        if (release.size > 0) onProgress((done.toFloat() / release.size).coerceAtMost(1f))
                    }
                }
            }
            val got = sha.digest().joinToString("") { "%02x".format(it) }
            if (file.length() != release.size || release.sha256 != null && got != release.sha256) {
                file.delete()
                throw IOException("La descarga ha llegado dañada: prueba otra vez")
            }
            file
        }

    /** Con la clave, si hay. Si GitHub no la acepta se prueba sin ella: con el repositorio público, una caducada no tiene que estorbar. */
    private suspend fun <T> get(url: String, accept: String, read: (Response) -> T): T {
        val token = settings.updateToken.first()
        if (token.isBlank()) return request(url, accept, null, read)
        return try {
            request(url, accept, token, read)
        } catch (withKey: GithubAccessException) {
            try {
                request(url, accept, null, read)
            } catch (_: GithubAccessException) {
                throw withKey
            }
        }
    }

    private suspend fun <T> request(url: String, accept: String, token: String?, read: (Response) -> T): T {
        val request = Request.Builder().url(url).header("Accept", accept)
            .apply { if (token != null) header("Authorization", "Bearer $token") } // OkHttp la quita si GitHub redirige a otro servidor
            .build()
        return withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                // Sin clave, GitHub deja 60 consultas por hora a cada dirección de internet.
                if (response.code == 429 || response.code == 403 && response.header("x-ratelimit-remaining") == "0") {
                    throw IOException("GitHub no admite más consultas por ahora: prueba dentro de una hora")
                }
                if (response.code in setOf(401, 403, 404)) throw GithubAccessException(withKey = token != null)
                if (!response.isSuccessful) throw IOException("GitHub HTTP ${response.code}")
                read(response)
            }
        }
    }

    /** Se la pasa a Android, que comprueba que viene firmada con la misma clave que la instalada. */
    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } } // las que se quedaran sin confirmar
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("hondana.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val result = Intent(context, AppUpdateReceiver::class.java)
            session.commit(PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
        }
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60 * 1000L

        /** «0.10.0» es más nueva que «0.9.1». Lo que no sean números (la «-debug» de las pruebas) no cuenta. */
        fun isNewer(version: String, than: String): Boolean {
            val a = numbers(version)
            val b = numbers(than)
            for (i in 0 until maxOf(a.size, b.size)) {
                val diff = (a.getOrNull(i) ?: 0) - (b.getOrNull(i) ?: 0)
                if (diff != 0) return diff > 0
            }
            return false
        }

        private fun numbers(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    }
}

private class GithubAccessException(val withKey: Boolean) : IOException(
    if (withKey) "GitHub no da acceso: revisa la clave o si ha caducado"
    else "No hay versiones publicadas o el repositorio es privado",
)

@Serializable
private data class GithubRelease(
    @SerialName("tag_name") val tag: String,
    @SerialName("body") val notes: String? = null,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
private data class GithubAsset(val id: Long, val name: String, val size: Long, val digest: String? = null)

/** Cómo va la instalación: Android pide confirmación o dice por qué no ha podido. */
class AppUpdateReceiver : BroadcastReceiver(), KoinComponent {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> Unit // Android reinicia la app
            PackageInstaller.STATUS_FAILURE_ABORTED -> get<AppUpdater>().failed("Instalación cancelada")
            else -> get<AppUpdater>().failed("Android no ha podido instalarla ($status)")
        }
    }
}
