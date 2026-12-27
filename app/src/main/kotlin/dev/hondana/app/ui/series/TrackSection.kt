package dev.hondana.app.ui.series

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.app.data.TrackProgress
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.tracker.mangaupdates.MangaUpdatesTracker
import dev.hondana.core.model.runCatchingCancellable
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.trackStatus
import dev.hondana.app.data.TrackRepository
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import android.text.format.DateUtils
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.vector.ImageVector
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.OptionRow
import dev.hondana.app.ui.components.RowIcon
import dev.hondana.app.ui.components.TrackerBadge
import kotlin.math.roundToInt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.aspectRatio
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import kotlinx.coroutines.delay

/** Color y dibujo de cada estado, para reconocerlo de un vistazo. */
internal fun TrackStatus.icon(): ImageVector = when (this) {
    TrackStatus.READING -> Icons.AutoMirrored.Filled.MenuBook
    TrackStatus.COMPLETED -> Icons.Default.CheckCircle
    TrackStatus.ON_HOLD -> Icons.Default.PauseCircle
    TrackStatus.DROPPED -> Icons.Default.Cancel
    TrackStatus.PLAN_TO_READ -> Icons.Default.Schedule
    TrackStatus.NOT_IN_LIST -> Icons.Default.RemoveCircleOutline
}

/** Lo que significa cada nota, con las palabras de MyAnimeList. */
private val SCORES = listOf("Sin nota", "Espantosa", "Horrible", "Muy mala", "Mala", "Regular", "Bien", "Buena", "Muy buena", "Excelente", "Obra maestra")

/**
 * Seguimiento de la serie: el de la propia app ([OwnRow]) y por dónde va en cada servicio con sesión. Al tocar uno vinculado se abre
 * [TrackSheet]; si no lo está, se busca para vincularlo.
 */
@Composable
fun TrackSection(series: SeriesEntity, chapters: List<ChapterEntity>, started: Boolean, onOpenOwn: () -> Unit, links: Map<String, TrackLinkEntity>, latestChapter: Int?, ui: TrackUi, onOpen: (String) -> Unit, onLink: (String) -> Unit, vm: SeriesViewModel) {
    OptionGroup(stringResource(R.string.seguimiento), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        row { OwnRow(series, OwnProgress.of(chapters), started, onOpenOwn) }
        ui.available.forEach { (id, name) ->
            val link = links[id]
            row { if (link != null) LinkedRow(link, name, latestChapter) { onOpen(id) } else UnlinkedRow(id, name, enabled = !ui.busy) { onLink(id) } }
        }
        ui.message?.let { row { OptionRow(it, icon = { RowIcon(Icons.Default.Info) }, modifier = Modifier.clickable { vm.clearTrackMessage() }) } }
    }
}

@Composable
private fun LinkedRow(link: TrackLinkEntity, name: String, latestChapter: Int?, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackerBadge(link.tracker)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (link.score > 0) {
                    Icon(Icons.Default.Star, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Text("${link.score}", style = MaterialTheme.typography.titleSmall)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(link.trackStatus().icon(), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    listOfNotNull(link.trackStatus().label(), progressLabel(link, latestChapter)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            progress(link, latestChapter)?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = { }) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun UnlinkedRow(id: String, name: String, enabled: Boolean, onLink: () -> Unit) = OptionRow(
    title = name,
    subtitle = stringResource(R.string.sin_vincular),
    icon = { TrackerBadge(id) },
    trailing = { FilledTonalButton(onClick = onLink, enabled = enabled) { Text(stringResource(R.string.vincular)) } },
)

/** De cuánto es la obra: lo que diga el servicio o, si aún se publica, lo que hay en la biblioteca. */
private fun total(link: TrackLinkEntity, latestChapter: Int?): Int? =
    link.totalChapters?.takeIf { it > 0 } ?: latestChapter?.takeIf { it >= link.chaptersRead && it > 0 }

private fun progress(link: TrackLinkEntity, latestChapter: Int?): Float? = when {
    link.chaptersRead > 0 -> total(link, latestChapter)?.let { link.chaptersRead / it.toFloat() }
    link.volumesRead > 0 -> link.totalVolumes?.takeIf { it > 0 }?.let { link.volumesRead / it.toFloat() }
    else -> null
}?.coerceIn(0f, 1f)

private fun progressLabel(link: TrackLinkEntity, latestChapter: Int?): String? = when {
    link.chaptersRead > 0 -> "Cap. ${link.chaptersRead}" + total(link, latestChapter)?.let { " de $it" }.orEmpty()
    link.volumesRead > 0 -> "Vol. ${link.volumesRead}" + link.totalVolumes?.let { " de $it" }.orEmpty()
    else -> null
}

/** Todo lo de una serie en un servicio: progreso, estado, nota y acciones. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackSheet(link: TrackLinkEntity, name: String, latestChapter: Int?, ui: TrackUi, vm: SeriesViewModel, onDismiss: () -> Unit) {
    HondanaSheet(onDismiss) {
        TrackDetails(link, name, latestChapter, ui, vm, onDismiss)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackDetails(link: TrackLinkEntity, name: String, latestChapter: Int?, ui: TrackUi, vm: SeriesViewModel, onUnlinked: () -> Unit) {
    val context = LocalContext.current
    var confirmUnlink by remember { mutableStateOf(false) }
    val series by vm.state.collectAsStateWithLifecycle()
    val byVolumes = remember(series.chapters) { TrackProgress.byVolumes(series.chapters) }
    var editing by remember { mutableStateOf<Int?>(null) } // el texto de lo que se corrige: capítulos o volúmenes
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TrackerBadge(link.tracker, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(link.title.ifBlank { "#${link.remoteId}" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.sincronizado_x, name, DateUtils.getRelativeTimeSpanString(link.lastSyncedEpochMs).toString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (ui.busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else FilledTonalIconButton(onClick = vm::syncTrack) { Icon(Icons.Default.Sync, stringResource(R.string.sincronizar)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure(stringResource(R.string.capitulos_leidos), "${link.chaptersRead}", total(link, latestChapter), Modifier.weight(1f), !ui.busy) { editing = R.string.capitulos_leidos }
            Figure(stringResource(R.string.volumenes_leidos), "${link.volumesRead}", link.totalVolumes?.takeIf { it > 0 }, Modifier.weight(1f), !ui.busy) { editing = R.string.volumenes_leidos }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.estado), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TrackStatus.entries.filter { it != TrackStatus.NOT_IN_LIST }.forEach { s ->
                    FilterChip(
                        selected = s == link.trackStatus(),
                        onClick = { vm.setTrackStatus(s) },
                        enabled = !ui.busy,
                        label = { Text(s.label()) },
                        leadingIcon = { Icon(s.icon(), null, Modifier.size(FilterChipDefaults.IconSize)) },
                    )
                }
            }
        }
        Score(link.score, enabled = !ui.busy, onSelect = vm::setTrackScore)
        ui.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { runCatchingCancellable { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(webUrl(link))) } },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.abrir_web))
            }
            OutlinedButton(
                onClick = { confirmUnlink = true },
                enabled = !ui.busy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.LinkOff, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.desvincular))
            }
        }
    }
    editing?.let { what ->
        val volumes = what == R.string.volumenes_leidos
        ProgressDialog(
            title = stringResource(what),
            value = if (volumes) link.volumesRead else link.chaptersRead,
            max = if (volumes) link.totalVolumes else link.totalChapters,
            // En un manga lo leído se marca por capítulos; en una novela, por volúmenes.
            inApp = volumes == byVolumes,
            onDismiss = { editing = null },
        ) { value, inApp -> if (volumes) vm.setTrackProgress(volumes = value, inApp = inApp) else vm.setTrackProgress(chapters = value, inApp = inApp) }
    }
    if (confirmUnlink) {
        AlertDialog(
            onDismissRequest = { confirmUnlink = false },
            icon = { Icon(Icons.Default.LinkOff, null) },
            title = { Text(stringResource(R.string.desvincular_de, name)) },
            text = { Text(stringResource(R.string.desvincular_explicacion, name)) },
            confirmButton = { TextButton(onClick = { confirmUnlink = false; vm.unlink(); onUnlinked() }) { Text(stringResource(R.string.desvincular), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmUnlink = false }) { Text(stringResource(R.string.cancelar)) } },
        )
    }
}

/** Un número grande con lo que cuenta debajo. Al tocarlo se corrige. */
@Composable
internal fun Figure(label: String, value: String, total: Int?, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) = Surface(onClick, modifier, enabled, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.headlineMedium)
            if (total != null) Text(" / $total", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Default.Edit, contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Corregir por dónde se va, escribiéndolo o de uno en uno. [inApp]: se puede ajustar a la vez lo leído en Hondana. */
@Composable
internal fun ProgressDialog(title: String, value: Int, max: Int?, inApp: Boolean, onDismiss: () -> Unit, onSave: (Int, Boolean) -> Unit) {
    var text by remember { mutableStateOf("$value") }
    var adjust by remember { mutableStateOf(inApp) }
    val limit = max?.takeIf { it > 0 } ?: MAX_PROGRESS
    val number = text.toIntOrNull()?.takeIf { it in 0..limit }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { text = "${number!! - 1}" }, enabled = number != null && number > 0) { Icon(Icons.Default.Remove, stringResource(R.string.uno_menos)) }
                    OutlinedTextField(
                        text, { new -> text = new.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true, isError = number == null,
                        textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    IconButton(onClick = { text = "${number!! + 1}" }, enabled = number != null && number < limit) { Icon(Icons.Default.Add, stringResource(R.string.uno_mas)) }
                }
                if (inApp) {
                    Row(Modifier.toggleable(adjust, role = Role.Checkbox) { adjust = it }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(adjust, null, Modifier.padding(end = 12.dp))
                        Text(stringResource(R.string.ajustar_lo_leido_en_hondana), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(number!!, inApp && adjust); onDismiss() }, enabled = number != null) { Text(stringResource(R.string.guardar)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) } },
    )
}

private const val MAX_PROGRESS = 99_999

/** Lo que puede tardar en llegar a la pantalla lo que se acaba de guardar. */
private const val SETTLE_MS = 300L

/** La nota se envía al soltar, no en cada paso. */
@Composable
internal fun Score(score: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    var value by remember(score) { mutableFloatStateOf(score.toFloat()) }
    // Cuando se deja de enviar se enseña la que ha quedado: si ha fallado, la de antes.
    LaunchedEffect(enabled) {
        if (enabled) { delay(SETTLE_MS); value = score.toFloat() }
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nota), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Default.Star, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(4.dp))
            val rounded = value.roundToInt()
            Text(if (rounded > 0) "$rounded · ${SCORES[rounded]}" else SCORES[0], style = MaterialTheme.typography.titleSmall)
        }
        Slider(value, { value = it }, valueRange = 0f..10f, steps = 9, enabled = enabled, onValueChangeFinished = { if (value.roundToInt() != score) onSelect(value.roundToInt()) })
    }
}

private fun webUrl(link: TrackLinkEntity): String = when (link.tracker) {
    TrackRepository.ANILIST -> "https://anilist.co/manga/${link.remoteId}"
    TrackRepository.MANGAUPDATES -> MangaUpdatesTracker.webUrl(link.remoteId)
    else -> "https://myanimelist.net/manga/${link.remoteId}"
}

fun TrackStatus.label() = when (this) {
    TrackStatus.READING -> "Leyendo"
    TrackStatus.COMPLETED -> "Completado"
    TrackStatus.ON_HOLD -> "En pausa"
    TrackStatus.DROPPED -> "Abandonado"
    TrackStatus.PLAN_TO_READ -> "Pendiente"
    TrackStatus.NOT_IN_LIST -> "No está en tu lista"
}

/** Buscador de un servicio para elegir la entrada que corresponde a la serie. */
@Composable
fun TrackSearchSheet(ui: TrackUi, onSearch: (String) -> Unit, onSelect: (TrackSearchResult) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf(ui.query) }
    HondanaSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(stringResource(R.string.buscar_en, ui.available.firstOrNull { it.first == ui.selected }?.second ?: ui.selected), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = { IconButton(onClick = { onSearch(query) }) { Icon(Icons.Default.Search, stringResource(R.string.buscar)) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            )
            if (ui.searching) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp)) }
        }
        LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            items(ui.results, key = { it.remoteId }) { result ->
                ResultRow(result, suggested = result.remoteId == ui.suggestedId, onClick = { onSelect(result) })
            }
        }
    }
}

@Composable
private fun ResultRow(result: TrackSearchResult, suggested: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(result.coverUrl, result.title, Modifier.width(48.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            if (suggested) Text(stringResource(R.string.enlace_de_la_fuente), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(result.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(
                result.mediaType?.mediaTypeLabel(),
                result.startYear?.toString(),
                result.totalVolumes?.let { stringResource(R.string.vol_2, it) },
                result.totalChapters?.let { stringResource(R.string.cap, it) },
            )
            if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun String.mediaTypeLabel() = when (this) {
    "manga" -> "Manga"
    "light_novel" -> "Novela ligera"
    "novel" -> "Novela"
    "one_shot" -> "One shot"
    "manhwa" -> "Manhwa"
    "manhua" -> "Manhua"
    "doujinshi" -> "Doujinshi"
    else -> replace('_', ' ').replaceFirstChar { it.uppercase() }
}
