package dev.hondana.app.ui.feed

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.hondana.core.database.ChapterWithSeries
import org.koin.compose.viewmodel.koinViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(onOpen: (seriesId: Long, chapterId: Long) -> Unit, vm: UpdatesViewModel = koinViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.novedades)) },
                actions = {
                    IconButton(onClick = { vm.checkNow() }, enabled = !state.checking) { Icon(Icons.Default.Refresh, stringResource(R.string.buscar_capitulos_nuevos)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.loaded && state.chapters.isEmpty()) {
                Empty(stringResource(R.string.aun_no_hay_capitulos_nuevos_hondana))
                return@Column
            }
            ChapterFeed(state.chapters, timeOf = { it.chapter.fetchedAtEpochMs }, onOpen = onOpen)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(onOpen: (seriesId: Long, chapterId: Long) -> Unit, vm: HistoryViewModel = koinViewModel()) {
    val history by vm.state.collectAsStateWithLifecycle()
    var confirmAll by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.historial)) },
                actions = {
                    if (!history.isNullOrEmpty()) {
                        IconButton(onClick = { confirmAll = true }) { Icon(Icons.Default.DeleteSweep, stringResource(R.string.borrar_todo_el_historial)) }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val list = history ?: return@Column
            if (list.isEmpty()) {
                Empty(stringResource(R.string.aqui_aparecera_lo_ultimo_que_hayas))
                return@Column
            }
            ChapterFeed(
                list,
                timeOf = { it.chapter.readAtEpochMs },
                onOpen = onOpen,
                trailing = { item ->
                    IconButton(onClick = { vm.forget(item.chapter.seriesId) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.quitar_del_historial)) }
                },
            )
        }
    }
    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(stringResource(R.string.borrar_el_historial)) },
            text = { Text(stringResource(R.string.se_olvidan_las_fechas_de_lectura)) },
            confirmButton = { TextButton(onClick = { vm.forgetAll(); confirmAll = false }) { Text(stringResource(R.string.borrar)) } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(stringResource(R.string.cancelar)) } },
        )
    }
}

/** Lista de capítulos agrupada por día. */
@Composable
private fun ChapterFeed(
    items: List<ChapterWithSeries>,
    timeOf: (ChapterWithSeries) -> Long?,
    onOpen: (Long, Long) -> Unit,
    trailing: (@Composable (ChapterWithSeries) -> Unit)? = null,
) {
    val zone = remember { ZoneId.systemDefault() }
    val groups = remember(items) {
        items.groupBy { item -> timeOf(item)?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } }
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        groups.forEach { (day, chapters) ->
            item(key = "day-$day") {
                Text(
                    dayLabel(day),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(chapters, key = { it.chapter.id }) { item ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(item.chapter.seriesId, item.chapter.id) }
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .alpha(if (item.chapter.isRead && trailing == null) 0.55f else 1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = item.seriesCover, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(44.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(item.seriesTitle, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            item.chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        timeOf(item)?.let {
                            Text(
                                Instant.ofEpochMilli(it).atZone(zone).toLocalTime().format(TIME),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (item.chapter.downloadedPath != null) Icon(Icons.Default.DownloadDone, stringResource(R.string.descargado), tint = MaterialTheme.colorScheme.tertiary)
                    trailing?.invoke(item)
                }
            }
        }
    }
}

private val TIME = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

private fun dayLabel(day: LocalDate?): String {
    if (day == null) return "Sin fecha"
    val today = LocalDate.now()
    return when (day) {
        today -> "Hoy"
        today.minusDays(1) -> "Ayer"
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
