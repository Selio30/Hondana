package dev.hondana.app.ui.series

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
import dev.hondana.app.data.TrackProgress
import dev.hondana.app.ui.components.ConfirmDialog
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.app.ui.components.OWN_TRACKING
import dev.hondana.app.ui.components.TrackerBadge
import dev.hondana.app.ui.label
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.api.TrackStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Por dónde se va según lo marcado en la app: capítulos o, en una novela, tomos ([volumes]). [last]: hasta dónde llega lo que hay. */
internal data class OwnProgress(val current: Int, val last: Int, val volumes: Boolean, val read: Int) {
    val label get() = (if (volumes) "Vol." else "Cap.") + " $current de $last"

    companion object {
        /** null: no van numerados, así que no hay un «por dónde». */
        fun of(chapters: List<ChapterEntity>): OwnProgress? {
            val volumes = TrackProgress.byVolumes(chapters)
            val last = TrackProgress.last(chapters).takeIf { it > 0 } ?: return null
            return OwnProgress(TrackProgress.from(chapters).let { if (volumes) it.volumes else it.chapters }, last, volumes, chapters.count { it.isRead })
        }
    }
}

/** «Por leer» quita también lo leído. Si hay algo ([read] capítulos), se pregunta antes: en el servidor se desmarca igual. */
@Composable
internal fun confirmingReset(read: Int, onStatus: (ReadingStatus?) -> Unit): (ReadingStatus?) -> Unit {
    var asking by remember { mutableStateOf(false) }
    if (asking) {
        ConfirmDialog(
            stringResource(R.string.volver_a_empezar), pluralStringResource(R.plurals.volver_a_empezar_detalle, read, read), stringResource(R.string.quitar_lo_leido),
            onConfirm = { onStatus(ReadingStatus.PLAN_TO_READ) }, onDismiss = { asking = false },
        )
    }
    return { if (it == ReadingStatus.PLAN_TO_READ && read > 0) asking = true else onStatus(it) }
}

/** El seguimiento propio de la serie en la ficha, encima de los servicios. Siempre está: no necesita cuenta. */
@Composable
internal fun OwnRow(series: SeriesEntity, progress: OwnProgress?, started: Boolean, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackerBadge(OWN_TRACKING)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.hondana), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (series.score > 0) {
                    Icon(Icons.Default.Star, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Text("${series.score}", style = MaterialTheme.typography.titleSmall)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon((series.readingStatus?.asTrack() ?: TrackStatus.NOT_IN_LIST).icon(), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    listOfNotNull(
                        series.readingStatus?.label() ?: stringResource(if (started) R.string.sin_estado else R.string.sin_empezar),
                        progress?.takeIf { it.current > 0 }?.label,
                        series.finishedOn?.takeIf { series.readingStatus == ReadingStatus.COMPLETED }?.let { stringResource(R.string.terminada_el, dateLabel(it)) }
                            ?: series.startedOn?.let { stringResource(R.string.desde_el, dateLabel(it)) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun OwnTrackSheet(series: SeriesEntity, chapters: List<ChapterEntity>, vm: SeriesViewModel, onDismiss: () -> Unit) = HondanaSheet(onDismiss) {
    val progress = remember(chapters) { OwnProgress.of(chapters) }
    OwnTrackDetails(series, progress, confirmingReset(chapters.count { it.isRead }, vm::setReadingStatus), vm::setOwnProgress, vm::setOwnScore, vm::setOwnDates)
}

/** Por dónde se va, estado, nota y fechas, sin salir de la app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OwnTrackDetails(
    series: SeriesEntity,
    progress: OwnProgress?,
    onStatus: (ReadingStatus?) -> Unit,
    onProgress: (upTo: Int) -> Unit,
    onScore: (Int) -> Unit,
    onDates: (startedOn: String?, finishedOn: String?) -> Unit,
) {
    var correcting by remember { mutableStateOf(false) }
    val figure = stringResource(if (progress?.volumes == true) R.string.volumenes_leidos else R.string.capitulos_leidos)
    var picking by remember { mutableStateOf<Int?>(null) } // el texto de la fecha que se cambia
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TrackerBadge(OWN_TRACKING, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(series.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(stringResource(R.string.seguimiento_propio), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (progress != null) Figure(figure, "${progress.current}", progress.last, Modifier.fillMaxWidth(), enabled = true) { correcting = true }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.estado), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReadingStatus.entries.forEach { s ->
                    FilterChip(
                        selected = s == series.readingStatus,
                        onClick = { onStatus(s.takeIf { it != series.readingStatus }) },
                        label = { Text(s.label()) },
                        leadingIcon = { Icon(s.asTrack().icon(), null, Modifier.size(FilterChipDefaults.IconSize)) },
                    )
                }
            }
        }
        Score(series.score, enabled = true, onSelect = onScore)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateFigure(stringResource(R.string.empezada), series.startedOn, Modifier.weight(1f), onClear = { onDates(null, series.finishedOn) }) { picking = R.string.empezada }
            DateFigure(stringResource(R.string.terminada), series.finishedOn, Modifier.weight(1f), onClear = { onDates(series.startedOn, null) }) { picking = R.string.terminada }
        }
        Text(stringResource(R.string.seguimiento_propio_explicacion), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (correcting && progress != null) {
        ProgressDialog(figure, progress.current, progress.last, inApp = false, onDismiss = { correcting = false }) { value, _ -> onProgress(value) }
    }
    picking?.let { what ->
        val start = what == R.string.empezada
        DateDialog(if (start) series.startedOn else series.finishedOn, onDismiss = { picking = null }) { date ->
            picking = null
            if (start) onDates(date, series.finishedOn) else onDates(series.startedOn, date)
        }
    }
}

/** Una fecha con lo que significa debajo. Al tocarla se cambia. */
@Composable
private fun DateFigure(label: String, date: String?, modifier: Modifier, onClear: () -> Unit, onClick: () -> Unit) =
    Surface(onClick, modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(date?.let(::dateLabel) ?: stringResource(R.string.sin_fecha), style = MaterialTheme.typography.titleMedium)
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (date != null) IconButton(onClear) { Icon(Icons.Default.Close, stringResource(R.string.quitar_la_fecha), Modifier.size(18.dp)) }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val initial = parseDate(date) ?: LocalDate.now()
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onPick(Instant.ofEpochMilli(state.selectedDateMillis!!).atZone(ZoneOffset.UTC).toLocalDate().toString()) }, enabled = state.selectedDateMillis != null) {
                Text(stringResource(R.string.guardar))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancelar)) } },
    ) { DatePicker(state) }
}

private fun ReadingStatus.asTrack(): TrackStatus = TrackStatus.valueOf(name)

private fun parseDate(date: String?): LocalDate? = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

internal fun dateLabel(date: String): String = parseDate(date)?.format(DATE) ?: date

private val DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
