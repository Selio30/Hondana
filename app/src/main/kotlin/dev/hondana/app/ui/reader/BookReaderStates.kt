@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import dev.hondana.app.R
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
internal fun NextVolumeCard(next: String, palette: Palette, modifier: Modifier, onClick: () -> Unit) {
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
                Text(stringResource(R.string.volumen_terminado), style = MaterialTheme.typography.labelMedium)
                Text(next, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onClick) { Text(stringResource(R.string.seguir)) }
        }
    }
}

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
    ModalBottomSheet(onDismissRequest = onDismiss) {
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
