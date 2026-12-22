package dev.hondana.source.api

/** Fuente cuyo servidor descarga capítulos para su propia biblioteca (Suwayomi). */
interface ServerDownloadsSource {
    suspend fun serverDownloads(): ServerDownloads

    /** Pide que siga con la cola si se ha parado. Puede tardar en contestar aunque ya haya arrancado. */
    suspend fun resumeServerDownloads()
}

/** Cola de descargas de un servidor. [running]: el descargador está en marcha. */
data class ServerDownloads(val running: Boolean, val series: List<ServerDownload>) {
    val pending: Int get() = series.sumOf { it.pending }
}

/** Una serie con capítulos en la cola del servidor. */
data class ServerDownload(
    val title: String,
    val coverUrl: String?,
    /** Capítulo que se está bajando y su avance de 0 a 1; null si la serie espera turno. */
    val chapter: String?,
    val progress: Float,
    /** Capítulos ya bajados y total de la serie. */
    val downloaded: Int,
    val total: Int,
    /** Capítulos que faltan, sin contar los que han fallado. */
    val pending: Int,
    val failed: Int,
)
