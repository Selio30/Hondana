package dev.hondana.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.CoverBackdrop
import dev.hondana.app.ui.components.ForgetDialog
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.database.cover
import androidx.compose.ui.graphics.luminance

/** Parte leída de una serie, de 0 a 1; null si no ha empezado o no se conocen sus capítulos. */
internal val SeriesWithUnread.readFraction: Float?
    get() = (chapterCount - unreadCount).takeIf { chapterCount > 0 && it > 0 }?.let { it / chapterCount.toFloat() }

/** «Seguir leyendo»: lo último, en grande y con lo que queda; lo anterior, en una fila. Manteniendo pulsada una serie se quita. */
@Composable
internal fun ContinueReading(series: List<SeriesEntity>, progress: Map<Long, SeriesWithUnread>, onContinue: (Long) -> Unit, onForget: (Long) -> Unit) {
    val latest = series.first()
    var forgetting by remember { mutableStateOf<SeriesEntity?>(null) }
    forgetting?.let { ForgetDialog(it.title, onForget = { onForget(it.id) }, onDismiss = { forgetting = null }) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Hero(latest, progress[latest.id], onForget = { forgetting = latest }) { onContinue(latest.id) }
        if (series.size > 1) {
            val older = series.drop(1)
            val row = rememberLazyListState()
            // Lo que se acaba de leer entra por la izquierda, y la fila se quedaría donde estaba, con eso escondido.
            var first by rememberSaveable { mutableStateOf(older.first().id) }
            LaunchedEffect(older.first().id) {
                if (first != older.first().id) row.scrollToItem(0)
                first = older.first().id
            }
            LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 4.dp)) {
                items(older, key = { it.id }) { s -> Small(s, progress[s.id]?.readFraction, onForget = { forgetting = s }) { onContinue(s.id) } }
            }
        }
    }
}

@Composable
private fun Hero(series: SeriesEntity, progress: SeriesWithUnread?, onForget: () -> Unit, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tap = Modifier.combinedClickable(
        onClickLabel = stringResource(R.string.seguir_leyendo_x, series.title), onLongClickLabel = stringResource(R.string.quitar_del_historial),
        onLongClick = onForget, onClick = onClick,
    )
    Box(Modifier.fillMaxWidth().height(184.dp).clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainerHigh).then(tap)) {
        CoverBackdrop(series.cover, Modifier.matchParentSize())
        // Oscurece (o aclara) hacia la derecha para que el texto se lea con cualquier portada.
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(scheme.surfaceContainerHigh.copy(alpha = 0.35f), scheme.surfaceContainerHigh.copy(alpha = 0.9f)))))
        Row(Modifier.matchParentSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Cover(series.cover, series.title, Modifier.width(101.dp).aspectRatio(2f / 3f), decorative = true)
            Column(Modifier.weight(1f).align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.widget_continue_title), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                Text(series.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (progress != null && progress.chapterCount > 0) {
                    val text = if (progress.unreadCount == 0) stringResource(R.string.al_dia) else pluralStringResource(R.plurals.quedan_x, progress.unreadCount, progress.unreadCount)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(progress = { progress?.readFraction ?: 0f }, modifier = Modifier.weight(1f), drawStopIndicator = { })
                    Box(Modifier.size(44.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.PlayArrow, null, tint = scheme.onPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun Small(series: SeriesEntity, fraction: Float?, onForget: () -> Unit, onClick: () -> Unit) = Column(
    Modifier.width(88.dp).clip(TILE_SHAPE).combinedClickable(onLongClickLabel = stringResource(R.string.quitar_del_historial), onLongClick = onForget, onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Box {
        Cover(series.cover, series.title, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
        CoverProgress(fraction, Modifier.align(Alignment.BottomCenter))
    }
    Text(series.title, Modifier.padding(start = 2.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Avance sobre el borde inferior de una portada. */
@Composable
internal fun CoverProgress(fraction: Float?, modifier: Modifier = Modifier) {
    if (fraction == null) return
    val scheme = MaterialTheme.colorScheme
    // Encima de una portada se ve el tono claro, también con el tema claro.
    val color = if (scheme.surface.luminance() > 0.5f) scheme.primaryContainer else scheme.primary
    Box(modifier.fillMaxWidth().padding(8.dp).height(4.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f))) {
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).clip(CircleShape).background(color))
    }
}
