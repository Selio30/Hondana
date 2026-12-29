package dev.hondana.app.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.model.ChapterFormat
import org.koin.compose.koinInject

/** Abre el lector adecuado según el formato del capítulo: imágenes/PDF (manga) o EPUB (novela ligera). */
@Composable
fun ReaderHost(
    seriesId: Long,
    chapterId: Long,
    autoSpeak: Boolean = false,
    annotationId: Long = 0,
    /** Hacia dónde se iba al llegar desde otro volumen: 1, adelante, y también para volver a leerlo; -1, atrás. */
    direction: Int = 0,
    onBack: () -> Unit,
    onOpenChapter: (id: Long, direction: Int) -> Unit,
    onOpenSeries: () -> Unit = onBack,
) {
    val db: HondanaDatabase = koinInject()
    val format by produceState<ChapterFormat?>(null, chapterId) {
        value = db.chapterDao().get(chapterId)?.format ?: ChapterFormat.IMAGES
    }
    when (format) {
        null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        ChapterFormat.EPUB -> BookReaderScreen(seriesId, chapterId, onBack, onOpenChapter, autoSpeak = autoSpeak, annotationId = annotationId, direction = direction, onOpenSeries = onOpenSeries)
        else -> ReaderScreen(seriesId = seriesId, chapterId = chapterId, onBack = onBack, onOpenChapter = { onOpenChapter(it, 0) })
    }
}
