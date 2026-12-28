@file:OptIn(ExperimentalReadiumApi::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.res.pluralStringResource
import dev.hondana.app.R
import dev.hondana.app.data.TapAction
import dev.hondana.app.data.TapInvert
import dev.hondana.app.data.TapLayout
import dev.hondana.app.data.TapZones
import dev.hondana.app.ui.components.HondanaSheet
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Publication

// Estados de carga, error y archivo perdido, índice y tarjeta de siguiente volumen.

@Composable
internal fun NextVolumeCard(next: String, palette: Palette, modifier: Modifier, onClose: () -> Unit, onClick: () -> Unit) {
    Surface(
        color = palette.background,
        contentColor = palette.content,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.navigationBarsPadding().padding(16.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.siguiente_volumen), style = MaterialTheme.typography.labelMedium)
                Text(next, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onClick) { Text(stringResource(R.string.seguir)) }
            // Tapa las últimas líneas: hay que poder quitarla.
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.cerrar)) }
        }
    }
}

/**
 * El paso al volumen anterior, que sale al retroceder desde la primera página: es como la pantalla entre capítulos de un manga. Retroceder otra vez
 * lo abre, y cualquier otra cosa vuelve al libro.
 */
@Composable
internal fun PreviousVolumePage(item: ReaderItem.Transition, palette: Palette, tapLayout: TapLayout, onOpen: () -> Unit, onClose: () -> Unit) {
    TransitionPage(
        item, Crossing(back = true), palette.content,
        Modifier.fillMaxSize().background(palette.background).onSwipe { forward -> if (forward) onClose() else onOpen() },
        onRetry = {},
        hint = stringResource(R.string.retrocede_otra_vez),
    ) { pos, size ->
        val action = TapZones.actionAt(tapLayout, TapInvert.NONE, pos.x / size.width, pos.y / size.height, rtl = false, vertical = false)
        if (action == TapAction.PREV) onOpen() else onClose()
    }
}

/** Resumen al terminar un volumen: progreso en la serie, tiempo, citas, trackers y qué hacer ahora. */
@Composable
internal fun VolumeEndSheet(
    title: String,
    end: VolumeEndUi,
    next: String?,
    onNext: () -> Unit,
    onSeries: () -> Unit,
    onDismiss: () -> Unit,
) {
    HondanaSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(stringResource(R.string.volumen_terminado), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            if (end.volumesTotal > 0) {
                Text(stringResource(R.string.volumenes_leidos_de, end.volumesRead, end.volumesTotal), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    progress = { end.volumesRead.toFloat() / end.volumesTotal },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
            }
            val details = buildList {
                if (end.seriesMinutes > 0) add(stringResource(R.string.tiempo_en_la_serie, formatMinutes(end.seriesMinutes)))
                if (end.quotes > 0) add(pluralStringResource(R.plurals.citas_guardadas, end.quotes, end.quotes))
                if (end.bookmarks > 0) add(pluralStringResource(R.plurals.marcadores, end.bookmarks, end.bookmarks))
                if (end.trackers.isNotEmpty()) add(stringResource(R.string.progreso_se_envia_a, end.trackers.joinToString(" y ")))
            }
            details.forEach { Text("· $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
            Spacer(Modifier.height(20.dp))
            if (next != null) {
                Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.empezar_volumen, next), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(stringResource(R.string.no_hay_mas_volumenes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
            }
            OutlinedButton(onClick = onSeries, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ir_a_la_serie)) }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.quedarme_en_este_libro)) }
        }
    }
}

private fun formatMinutes(minutes: Long): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

@Composable
internal fun LoadingState(status: String, palette: Palette) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = palette.content)
        Spacer(Modifier.height(16.dp))
        Text(status, color = palette.content)
    }
}

@Composable
internal fun MissingLocalState(message: String, palette: Palette, onRelink: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = palette.content, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRelink) { Text(stringResource(R.string.localizar_archivo)) }
        TextButton(onClick = onBack) { Text(stringResource(R.string.volver)) }
    }
}

@Composable
internal fun ErrorState(message: String, palette: Palette, onRetry: () -> Unit, onRedownload: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = palette.content, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(stringResource(R.string.reintentar)) }
        OutlinedButton(onClick = onRedownload) { Text(stringResource(R.string.volver_a_descargar)) }
        TextButton(onClick = onBack) { Text(stringResource(R.string.volver)) }
    }
}

@Composable
internal fun TocSheet(publication: Publication, current: String?, onDismiss: () -> Unit, onSelect: (Link) -> Unit) {
    val entries = remember(publication) {
        publication.tableOfContents.flattenWithDepth().ifEmpty { publication.readingOrder.map { it to 0 } }
    }
    HondanaSheet(onDismiss) {
        Text(stringResource(R.string.indice), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(entries) { (link, depth) ->
                val selected = link.title != null && link.title == current
                Text(
                    link.title ?: link.href.toString(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(link) }
                        .padding(start = (24 + depth * 16).dp, end = 24.dp, top = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}

internal fun List<Link>.flattenWithDepth(depth: Int = 0): List<Pair<Link, Int>> =
    flatMap { listOf(it to depth) + it.children.flattenWithDepth(depth + 1) }
