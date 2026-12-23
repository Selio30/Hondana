package dev.hondana.app.ui.feed

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.ui.components.ForgetDialog
import dev.hondana.core.database.ChapterWithSeries
import org.koin.compose.viewmodel.koinViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Button
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.EmptyState
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import dev.hondana.app.ui.components.groupedRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.pluralStringResource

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
                EmptyState(Icons.Default.NewReleases, stringResource(R.string.aun_no_hay_capitulos_nuevos_hondana)) {
                    Button(onClick = { vm.checkNow() }, enabled = !state.checking) { Text(stringResource(R.string.buscar_capitulos_nuevos)) }
                }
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
    var forgetting by remember { mutableStateOf<ChapterWithSeries?>(null) }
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
                EmptyState(Icons.Default.WatchLater, stringResource(R.string.aqui_aparecera_lo_ultimo_que_hayas))
                return@Column
            }
            ChapterFeed(
                list,
                timeOf = { it.chapter.readAtEpochMs },
                onOpen = onOpen,
                trailing = { item ->
                    IconButton(onClick = { forgetting = item }) { Icon(Icons.Default.Close, stringResource(R.string.quitar_del_historial), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                },
            )
        }
    }
    forgetting?.let { item -> ForgetDialog(item.seriesTitle, onForget = { vm.forget(item.chapter.seriesId) }, onDismiss = { forgetting = null }) }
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
    var expanded by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        groups.forEach { (day, chapters) ->
            val rows = feedRows(chapters, expanded)
            item(key = "day-$day") {
                Text(
                    dayLabel(day),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 32.dp, top = 20.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(rows, key = { _, row -> if (row is FeedRow.One) row.item.chapter.id else "mas-${(row as FeedRow.More).firstId}" }) { i, row ->
                if (row is FeedRow.More) {
                    TextButton(
                        onClick = { expanded = expanded + row.firstId },
                        modifier = Modifier.animateItem().groupedRow(i, rows.size),
                        shape = RectangleShape,
                    ) { Text(pluralStringResource(R.plurals.ver_x_mas, row.count, row.count)) }
                    return@itemsIndexed
                }
                val (item, repeated) = row as FeedRow.One
                val time = timeOf(item)?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime().format(TIME) }
                Row(
                    Modifier.animateItem().groupedRow(i, rows.size)
                        .clickable { onOpen(item.chapter.seriesId, item.chapter.id) }
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = if (repeated) 0.dp else 12.dp)
                        .alpha(if (item.chapter.isRead && trailing == null) 0.55f else 1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (repeated) Spacer(Modifier.width(48.dp))
                    else Cover(item.seriesCover, item.seriesTitle, Modifier.width(48.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true)
                    Column(Modifier.weight(1f)) {
                        if (!repeated) Text(item.seriesTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            item.chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!repeated && time != null) Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.chapter.downloadedPath != null) {
                        Icon(Icons.Default.DownloadDone, stringResource(R.string.descargado), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    trailing?.invoke(item)
                }
            }
        }
    }
}

/** Fila de una lista por días: un capítulo, o cuántos más hay de su serie sin enseñar. */
internal sealed interface FeedRow {
    /** [repeated]: va debajo de otro de la misma serie, así que no repite portada ni título. */
    data class One(val item: ChapterWithSeries, val repeated: Boolean) : FeedRow
    /** [firstId]: el primer capítulo de la tanda; una serie puede tener varias en el mismo día. */
    data class More(val firstId: Long, val count: Int) : FeedRow
}

/** Junta los capítulos seguidos de cada serie. De las tandas de más de [MAX_RUN] enseña los primeros, salvo de las que estén en [expanded]. */
internal fun feedRows(chapters: List<ChapterWithSeries>, expanded: Collection<Long>): List<FeedRow> = buildList {
    var start = 0
    while (start < chapters.size) {
        val first = chapters[start].chapter
        val run = chapters.subList(start, chapters.size).takeWhile { it.chapter.seriesId == first.seriesId }
        val shown = if (run.size <= MAX_RUN || first.id in expanded) run.size else MAX_RUN - 1
        run.take(shown).forEachIndexed { i, item -> add(FeedRow.One(item, repeated = i > 0)) }
        if (shown < run.size) add(FeedRow.More(first.id, run.size - shown))
        start += run.size
    }
}

private const val MAX_RUN = 4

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
