package dev.hondana.app.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
import dev.hondana.source.api.ServerDownload
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import dev.hondana.app.ui.components.BadgeTone
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.EmptyState
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import dev.hondana.app.ui.components.groupedItemColors
import dev.hondana.app.ui.components.groupedRow

/** Pestaña «Servidor» de Descargas: qué series está bajando, por dónde va cada una y si se ha parado. */
@Composable
internal fun ServerQueue(state: ServerDownloadsState, modifier: Modifier = Modifier) {
    val downloads = state.downloads
    if (downloads == null || downloads.series.isEmpty()) {
        when {
            state.error != null -> EmptyState(Icons.Default.CloudOff, state.error, modifier, BadgeTone.ERROR)
            downloads == null -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> EmptyState(Icons.Default.CloudDone, stringResource(R.string.el_servidor_no_tiene_nada_pendiente), modifier)
        }
        return
    }
    LazyColumn(modifier.fillMaxSize()) {
        item {
            val left = pluralStringResource(R.plurals.capitulos_por_bajar, downloads.pending, downloads.pending)
            val (text, color) = when {
                state.error != null -> state.error to MaterialTheme.colorScheme.error
                state.stopped -> stringResource(R.string.parado_x, left) to MaterialTheme.colorScheme.error
                else -> left to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = color, style = MaterialTheme.typography.titleSmall)
        }
        itemsIndexed(downloads.series) { i, series -> ServerRow(series, Modifier.groupedRow(i, downloads.series.size)) }
        item { Spacer(Modifier.height(88.dp)) } // sitio para el botón de reanudar
    }
}

@Composable
private fun ServerRow(series: ServerDownload, modifier: Modifier) = ListItem(
    colors = groupedItemColors(),
    modifier = modifier,
    leadingContent = { Cover(series.coverUrl, series.title, Modifier.width(48.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true) },
    headlineContent = { Text(series.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    supportingContent = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val now = series.chapter?.let { "$it · ${(series.progress * 100).toInt()} %" } ?: stringResource(R.string.en_cola)
            Text(now, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (series.total > 0) {
                LinearProgressIndicator(progress = { (series.downloaded + series.progress) / series.total }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.x_de_y_capitulos, series.downloaded, series.total), style = MaterialTheme.typography.labelSmall)
            }
            if (series.failed > 0) {
                Text(
                    pluralStringResource(R.plurals.capitulos_con_error, series.failed, series.failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    },
)
