package dev.hondana.app.ui.downloads

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.DownloadState
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.cover
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private data class QueueEntry(val chapter: ChapterEntity, val series: SeriesEntity, val state: DownloadState)

/** Pantalla de cola de descargas activas (estilo Mihon). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    downloads: DownloadRepository = koinInject(),
    db: HondanaDatabase = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val paused by downloads.paused.collectAsStateWithLifecycle()
    val queueFlow = androidx.compose.runtime.remember(downloads, db) {
        combine(downloads.observeStates(), db.seriesDao().observeLibrary()) { states, _ ->
            states.entries.mapNotNull { (chapterId, state) ->
                val ch = db.chapterDao().get(chapterId) ?: return@mapNotNull null
                val s = db.seriesDao().get(ch.seriesId) ?: return@mapNotNull null
                QueueEntry(ch, s, state)
            }.sortedWith(
                compareBy<QueueEntry>(
                    {
                        when (it.state) {
                            is DownloadState.Running -> 0
                            DownloadState.Queued -> 1
                            DownloadState.Failed -> 2
                        }
                    },
                    { it.series.title.lowercase() },
                    { it.chapter.number },
                ),
            )
        }
    }
    val queue by queueFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (queue.isEmpty()) stringResource(R.string.descargas) else stringResource(R.string.descargas_2, queue.size)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) } },
                actions = {
                    if (queue.isNotEmpty()) {
                        IconButton(onClick = { downloads.cancelAll() }) {
                            Icon(Icons.Default.DeleteSweep, stringResource(R.string.cancelar_toda_la_cola))
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (queue.isNotEmpty() || paused) {
                ExtendedFloatingActionButton(
                    onClick = { scope.launch { downloads.setPaused(!paused) } },
                    icon = { Icon(if (paused) Icons.Default.PlayArrow else Icons.Default.Pause, null) },
                    text = { Text(if (paused) stringResource(R.string.reanudar) else stringResource(R.string.pausar)) },
                )
            }
        },
    ) { padding ->
        if (queue.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.no_hay_descargas_en_curso_ni), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(queue, key = { it.chapter.id }) { entry ->
                    ListItem(
                        leadingContent = {
                            AsyncImage(
                                model = entry.series.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(42.dp).height(62.dp).clip(RoundedCornerShape(6.dp)),
                            )
                        },
                        headlineContent = { Text(entry.series.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Column {
                                Text(entry.chapter.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                when (val st = entry.state) {
                                    is DownloadState.Running -> {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.weight(1f))
                                            Text("${(st.progress * 100).toInt()} %", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    DownloadState.Queued -> Text(
                                        if (paused) stringResource(R.string.en_pausa) else stringResource(R.string.en_cola),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    DownloadState.Failed -> Text(
                                        stringResource(R.string.error_al_descargar),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        },
                        trailingContent = {
                            Row {
                                if (entry.state == DownloadState.Failed) {
                                    IconButton(onClick = { scope.launch { downloads.enqueue(listOf(entry.chapter)) } }) {
                                        Icon(Icons.Default.Refresh, stringResource(R.string.reintentar))
                                    }
                                }
                                IconButton(onClick = { downloads.cancel(entry.chapter) }) {
                                    Icon(Icons.Default.Close, stringResource(R.string.cancelar))
                                }
                            }
                        },
                    )
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
    }
}
