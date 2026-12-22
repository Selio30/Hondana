package dev.hondana.app.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import androidx.core.content.FileProvider
import dev.hondana.app.BuildConfig
import dev.hondana.app.CrashActivity
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

/**
 * Si la app falla, guarda por qué para poder compartirlo. No usa Koin: tiene que servir también cuando lo que
 * falla es el arranque.
 */
class CrashReports(private val context: Context) {

    private val folder get() = File(context.filesDir, "crash")
    private val file get() = File(folder, "hondana-fallo.txt")
    private val unseen get() = File(folder, "sin-ver")

    /** El último informe, o null si no ha habido ninguno. */
    fun last(): String? = file.takeIf { it.isFile }?.readText()

    /** Cuándo fue el último fallo. */
    fun lastAt(): Long = file.lastModified()

    /** El último informe si todavía no se ha enseñado: la app no estaba a la vista cuando falló. */
    fun pending(): String? = if (unseen.exists()) last() else null

    fun markSeen() {
        unseen.delete()
    }

    fun delete() {
        folder.deleteRecursively()
    }

    fun install() = Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        runCatching { save(error, thread.name) }
        // Con la app en segundo plano Android no deja abrir pantallas: el informe se enseña la próxima vez.
        runCatching { context.startActivity(Intent(context, CrashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
        Process.killProcess(Process.myPid())
        exitProcess(1)
    }

    internal fun save(error: Throwable, thread: String) {
        folder.mkdirs()
        file.writeText(hideSecrets(report(error, thread)))
        unseen.createNewFile()
    }

    private fun report(error: Throwable, thread: String) = buildString {
        appendLine("Hondana ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${revision()?.let { " · $it" }.orEmpty()}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})")
        appendLine("${time(System.currentTimeMillis())} · hilo $thread")
        appendLine()
        appendLine(error.stackTraceToString().trim())
        val exits = runCatching { previousExits() }.getOrDefault(emptyList())
        if (exits.isNotEmpty()) {
            appendLine()
            appendLine("Cierres anteriores:")
            exits.forEach(::appendLine)
        }
    }

    private fun previousExits(): List<String> =
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, MAX_EXITS)
            .filter { it.reason in FAILURES }
            .map { "${time(it.timestamp)} · ${FAILURES[it.reason]} · ${it.description.orEmpty().take(200)}" }

    /** Para compartirlo como archivo. */
    fun shareIntent(): Intent {
        val copy = File(context.cacheDir, "shared").apply { mkdirs() }.resolve(file.name)
        file.copyTo(copy, overwrite = true)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Fallo de Hondana ${BuildConfig.VERSION_NAME}").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, null)
    }

    companion object {
        private const val MAX_EXITS = 5
        private val FAILURES = mapOf(
            ApplicationExitInfo.REASON_ANR to "no respondía",
            ApplicationExitInfo.REASON_CRASH to "fallo",
            ApplicationExitInfo.REASON_CRASH_NATIVE to "fallo nativo",
            ApplicationExitInfo.REASON_LOW_MEMORY to "sin memoria",
        )
        private val SECRET_PARAM = Regex("""(?i)([?&](?:api_?key|key|token|access_token|refresh_token|code|password|pass)=)[^&\s"']+""")
        private val SECRET_HEADER = Regex("""(?i)\b((?:Bearer|Basic)\s+|(?:Cookie|Authorization|x-api-key):\s*)\S+""")

        /** El informe sale de la app: las direcciones pueden llevar claves dentro. */
        internal fun hideSecrets(text: String): String =
            text.replace(SECRET_PARAM, "$1***").replace(SECRET_HEADER, "$1***")

        /** Commit con el que se compiló, si el APK lo dice. */
        fun revision(): String? = runCatching {
            CrashReports::class.java.classLoader!!.getResource("META-INF/version-control-info.textproto")!!.readText()
                .let { Regex("""revision:\s*"([0-9a-f]{7})""").find(it)?.groupValues?.get(1) }
        }.getOrNull()

        private fun time(ms: Long): String = DateTimeFormatter.ofPattern("d/M/yyyy H:mm:ss").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    }
}
