package dev.hondana.app.ui.downloads

import android.net.ConnectivityManager
import androidx.compose.ui.platform.LocalContext
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.ui.components.ConfirmDialog
import dev.hondana.app.ui.components.label
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.hondana.app.data.QueueItem
import dev.hondana.core.database.ChapterEntity
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.DownloadDone
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.EmptyState
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import dev.hondana.app.ui.components.groupedItemColors
import dev.hondana.app.ui.components.groupedRow

/** Descargas en curso: las de este móvil y, si hay un servidor que descarga por su cuenta, las suyas. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    downloads: DownloadRepository = koinInject(),
    server: ServerDownloadsViewModel = koinViewModel(),
    settings: SettingsRepository = koinInject(),
    /** El de la app: cancelar o reordenar una cola larga se termina aunque se salga de aquí. */
    scope: CoroutineScope = koinInject(),
) {
    var confirmCancel by remember { mutableStateOf(false) }
    val paused by remember { downloads.paused }.collectAsStateWithLifecycle(initialValue = false)
    val queue by remember { downloads.observeQueue() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val onlyWifi by remember { settings.downloads.map { it.onlyWifi } }.collectAsStateWithLifecycle(initialValue = false)
    val context = LocalContext.current
    val waitsForWifi = remember(queue, onlyWifi) { onlyWifi && context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered }
    val serverState by server.state.collectAsStateWithLifecycle()
    var onServer by rememberSaveable { mutableStateOf(false) }

    if (onServer) {
        LifecycleStartEffect(server) {
            server.watch()
            onStopOrDispose { server.stopWatching() }
        }
    }

    if (confirmCancel) {
        ConfirmDialog(
            stringResource(R.string.cancelar_la_cola), stringResource(R.string.cancelar_la_cola_detalle), stringResource(R.string.cancelar_todo_2),
            onConfirm = { scope.launch { downloads.cancelAll() } }, onDismiss = { confirmCancel = false },
        )
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(if (queue.isEmpty() || onServer) stringResource(R.string.descargas) else stringResource(R.string.descargas_2, queue.size)) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) } },
                    actions = {
                        if (onServer) return@TopAppBar
                        if (queue.count { it.state is DownloadState.Failed } > 1) {
                            IconButton(onClick = { scope.launch { downloads.retryFailed() } }) {
                                Icon(Icons.Default.Refresh, stringResource(R.string.reintentar_las_que_fallaron))
                            }
                        }
                        if (queue.isNotEmpty()) {
                            IconButton(onClick = { confirmCancel = true }) {
                                Icon(Icons.Default.DeleteSweep, stringResource(R.string.cancelar_toda_la_cola))
                            }
                        }
                    },
                )
                if (serverState.available) {
                    PrimaryTabRow(selectedTabIndex = if (onServer) 1 else 0) {
                        Tab(!onServer, { onServer = false }, text = { Text(stringResource(R.string.este_movil)) })
                        Tab(onServer, { onServer = true }, text = { Text(stringResource(R.string.servidor)) })
                    }
                }
            }
        },
        floatingActionButton = {
            when {
                onServer -> if (serverState.stopped) {
                    val label = stringResource(if (serverState.resuming) R.string.reanudando else R.string.reanudar)
                    ActionButton(label, Icons.Default.PlayArrow, onClick = server::resume)
                }
                queue.isNotEmpty() || paused -> ActionButton(
                    label = stringResource(if (paused) R.string.reanudar else R.string.pausar),
                    icon = if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    onClick = { scope.launch { downloads.setPaused(!paused) } },
                )
            }
        },
    ) { padding ->
        when {
            onServer -> ServerQueue(serverState, Modifier.padding(padding))
            queue.isEmpty() -> EmptyState(Icons.Default.DownloadDone, stringResource(R.string.no_hay_descargas_en_curso_ni), Modifier.padding(padding))
            else -> PhoneQueue(
                queue = queue,
                paused = paused,
                waitsForWifi = waitsForWifi,
                onRetry = { scope.launch { downloads.enqueue(listOf(it)) } },
                onCancel = { chapters -> scope.launch { downloads.cancel(chapters) } },
                onMove = { chapters, first -> scope.launch { downloads.move(chapters.map { it.id }, first) } },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, onClick: () -> Unit) = ExtendedFloatingActionButton(
    onClick = onClick,
    // Los lectores de pantalla solo leen la descripción del icono, no el texto.
    icon = { Icon(icon, label) },
    text = { Text(label) },
)

@Composable
private fun PhoneQueue(
    queue: List<QueueItem>,
    paused: Boolean,
    waitsForWifi: Boolean,
    onRetry: (ChapterEntity) -> Unit,
    onCancel: (List<ChapterEntity>) -> Unit,
    onMove: (List<ChapterEntity>, first: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier.fillMaxSize()) {
        itemsIndexed(queue, key = { _, entry -> entry.chapter.id }) { i, entry ->
            ListItem(
                colors = groupedItemColors(),
                modifier = Modifier.animateItem().groupedRow(i, queue.size),
                leadingContent = { Cover(entry.cover, entry.seriesTitle, Modifier.width(48.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true) },
                headlineContent = { Text(entry.seriesTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Column {
                        Text(entry.chapter.label(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        when (val st = entry.state) {
                            is DownloadState.Running -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.weight(1f))
                                    Text("${(st.progress * 100).toInt()} %", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            DownloadState.Queued -> Text(
                                stringResource(if (paused) R.string.en_pausa else if (waitsForWifi) R.string.esperando_a_la_wifi else R.string.en_cola),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            is DownloadState.Failed -> Text(
                                stringResource(R.string.error_al_descargar_motivo, st.reason),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                trailingContent = {
                    Row {
                        if (entry.state is DownloadState.Failed) {
                            IconButton(onClick = { onRetry(entry.chapter) }, modifier = Modifier.size(40.dp)) {
                                Icon(Icons.Default.Refresh, stringResource(R.string.reintentar))
                            }
                        }
                        IconButton(onClick = { onCancel(listOf(entry.chapter)) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Default.Close, stringResource(R.string.cancelar))
                        }
                        QueueMenu(
                            series = { queue.filter { it.chapter.seriesId == entry.chapter.seriesId }.map { it.chapter } },
                            chapter = entry.chapter,
                            onMove = onMove,
                            onCancel = onCancel,
                        )
                    }
                },
            )
        }
        item { Spacer(Modifier.height(88.dp)) }
    }
}

/** Cambiar el orden: un capítulo suelto o su serie entera. */
@Composable
private fun QueueMenu(
    series: () -> List<ChapterEntity>,
    chapter: ChapterEntity,
    onMove: (List<ChapterEntity>, first: Boolean) -> Unit,
    onCancel: (List<ChapterEntity>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    @Composable
    fun Option(text: Int, icon: ImageVector, action: () -> Unit) = DropdownMenuItem(
        text = { Text(stringResource(text)) },
        leadingIcon = { Icon(icon, null) },
        onClick = {
            open = false
            action()
        },
    )
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, stringResource(R.string.mas_opciones)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Option(R.string.bajar_antes_este_capitulo, Icons.Default.KeyboardArrowUp) { onMove(listOf(chapter), true) }
            Option(R.string.bajar_antes_esta_serie, Icons.Default.VerticalAlignTop) { onMove(series(), true) }
            Option(R.string.dejar_esta_serie_para_el_final, Icons.Default.VerticalAlignBottom) { onMove(series(), false) }
            Option(R.string.cancelar_esta_serie, Icons.Default.DeleteSweep) { onCancel(series()) }
        }
    }
}
