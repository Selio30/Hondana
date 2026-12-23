package dev.hondana.app.data

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Carpeta «Hondana» de la memoria del móvil, con las descargas y las copias de seguridad. Se ve desde cualquier explorador
 * de archivos y no se borra al desinstalar la app.
 *
 * Fuera de su carpeta privada, Android solo deja escribir con «Acceso a todos los archivos». Mientras no se dé, las descargas
 * siguen en la privada ([privateDownloads]); al darlo, [DownloadMover] las pasa a la compartida.
 */
class HondanaFolder(val root: File, val privateDownloads: File, private val isAllowed: () -> Boolean) {

    constructor(context: Context) : this(
        // La app de pruebas tiene la suya: si compartieran carpeta, una borraría lo de la otra.
        root = File(Environment.getExternalStorageDirectory(), if (context.packageName.endsWith(".debug")) "Hondana (pruebas)" else "Hondana"),
        privateDownloads = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads"),
        isAllowed = Environment::isExternalStorageManager,
    )

    /** Si se puede escribir en ella. */
    val allowed: Boolean get() = isAllowed()

    /** Lo mismo, para seguirlo. Android no avisa al dar o quitar el permiso: se mira al volver a la app ([refresh]). */
    val access: StateFlow<Boolean> get() = _access
    private val _access = MutableStateFlow(isAllowed())

    fun refresh() {
        _access.value = isAllowed()
    }

    val sharedDownloads = File(root, DOWNLOADS)
    val downloads: File get() = if (allowed) sharedDownloads else privateDownloads
    val backups = File(root, BACKUPS)

    /** La crea si falta. Con `.nomedia` la galería no enseña cada página de manga como si fuera una foto. */
    fun prepare() {
        if (!allowed) return
        root.mkdirs()
        File(root, ".nomedia").createNewFile()
    }

    companion object {
        private const val DOWNLOADS = "Descargas"
        private const val BACKUPS = "Copias"

        /** Para enseñar dónde está cada cosa. */
        const val DOWNLOADS_NAME = "Hondana/$DOWNLOADS"
        const val BACKUPS_NAME = "Hondana/$BACKUPS"
    }
}

/**
 * Dirección de una imagen guardada en el móvil, para Coil. Va codificada entera: si una ruta lleva espacios (`%20`) y también
 * tildes o letras japonesas sin codificar, Coil 3.7 estropea estas al leerla y no encuentra el archivo.
 */
internal fun File.imageUrl(): String = toURI().toASCIIString()

/**
 * Nombre para una carpeta o un archivo que se entienda desde fuera de la app y valga también en Windows, donde los puntos y
 * espacios del final y `\ / : * ? " < > |` no se admiten.
 */
internal fun fileName(text: String): String {
    val clean = text.replace(Regex("""\s*[/\\:|]\s*"""), " - ").replace('"', '\'').replace(Regex("""[*?<>\p{Cntrl}]"""), "")
        .replace(Regex("""\s+"""), " ").trim(' ', '.', '-')
    // Android admite 255 bytes por nombre, y una letra japonesa ocupa tres.
    var short = clean
    while (short.toByteArray().size > MAX_NAME_BYTES) short = short.dropLast(if (short.last().isLowSurrogate()) 2 else 1)
    return short.trim(' ', '.', '-').ifEmpty { "Sin título" }
}

/**
 * Nombres para una lista de cosas que van en la misma carpeta, por [id]. Si dos se llaman igual, llevan detrás su id. No
 * distingue mayúsculas, como la memoria del móvil.
 */
internal fun <T> fileNames(items: List<T>, id: (T) -> String, name: (T) -> String): Map<String, String> {
    val names = items.associate { id(it) to fileName(name(it)) }
    val repeated = names.values.groupingBy { it.lowercase() }.eachCount().filterValues { it > 1 }.keys
    return names.mapValues { (id, name) -> if (name.lowercase() in repeated) "$name [${DownloadRepository.safe(id)}]" else name }
}

/** Deja sitio para el id de los repetidos, la extensión y el `.part` de lo que está a medias. */
private const val MAX_NAME_BYTES = 180
