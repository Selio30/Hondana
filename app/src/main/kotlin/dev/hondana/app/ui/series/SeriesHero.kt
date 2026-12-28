package dev.hondana.app.ui.series

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
import dev.hondana.app.ui.components.COVER_SHAPE
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.CoverBackdrop
import dev.hondana.app.ui.components.label
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.cover
import dev.hondana.app.ui.components.TappedCover
import dev.hondana.app.ui.components.sharedCover
import dev.hondana.app.ui.components.rememberSharedCover
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow

/** Cabecera de la ficha: la portada, de qué obra se trata y, sobre todo, por dónde se va y cómo seguir. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeriesHero(
    seriesId: Long,
    /** Null mientras llega de la base de datos. */
    series: SeriesEntity?,
    tags: List<String>,
    readCount: Int,
    total: Int,
    /** Capítulo que toca; null si está todo leído o aún no se conocen. */
    next: ChapterEntity?,
    started: Boolean,
    topPadding: Dp,
    onRead: (ChapterEntity) -> Unit,
    actions: @Composable () -> Unit,
) = Box(Modifier.fillMaxWidth()) {
    val scheme = MaterialTheme.colorScheme
    val cover = series?.cover ?: TappedCover.of(seriesId)
    CoverBackdrop(cover, Modifier.matchParentSize().alpha(0.6f))
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(scheme.surface.copy(alpha = 0.25f), scheme.surface.copy(alpha = 0.7f), scheme.surface))))
    Column(Modifier.padding(top = topPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.Bottom) {
            Cover(cover, series?.title.orEmpty(), Modifier.sharedCover(rememberSharedCover(seriesId)).width(132.dp).aspectRatio(2f / 3f).shadow(16.dp, COVER_SHAPE), decorative = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(series?.title.orEmpty(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
                series?.authors?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                FlowRow(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { tags.forEach { Tag(it) } }
            }
        }
        if (total > 0) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    Text(stringResource(R.string.leidos, readCount, total), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.x_por_ciento, readCount * 100 / total), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                }
                LinearProgressIndicator(progress = { readCount.toFloat() / total }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), drawStopIndicator = { })
            }
        }
        if (next != null) {
            Button(onClick = { onRead(next) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(56.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                Icon(Icons.Default.PlayArrow, null)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(if (started) R.string.continuar_x else R.string.empezar_x, next.label()),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

/** Dato corto en una ficha: el estado de publicación, el servidor… */
@Composable
private fun Tag(text: String) = Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f)) {
    Text(text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
}

/** Acción rápida: el icono en su ficha, con color si está puesta, y el nombre debajo. */
@Composable
internal fun ActionButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.width(80.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(width = 60.dp, height = 40.dp).clip(CircleShape).background(if (active) scheme.primaryContainer else scheme.surfaceContainerHighest.copy(alpha = 0.8f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(22.dp), tint = if (active) scheme.onPrimaryContainer else scheme.onSurfaceVariant) }
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) scheme.primary else scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
