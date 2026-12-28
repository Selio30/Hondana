package dev.hondana.app.ui.series

import androidx.compose.runtime.saveable.rememberSaveable
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.IndeterminateCheckBox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.ChapterPrefs
import dev.hondana.app.data.ChapterSort
import dev.hondana.app.data.TriFilter
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.core.database.SeriesEntity

/** Hoja de filtros, orden y vista de capítulos (por serie o guardar como predeterminado). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChapterSettingsSheet(
    prefs: ChapterPrefs,
    /** Los capítulos se pueden agrupar por tomos. */
    hasTomes: Boolean,
    onChange: ((ChapterPrefs) -> ChapterPrefs) -> Unit,
    onSetDefault: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    HondanaSheet(onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.filtrar_capitulos), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            TriFilterRow(stringResource(R.string.sin_leer), prefs.unread) { v -> onChange { it.copy(unread = v) } }
            TriFilterRow(stringResource(R.string.descargados), prefs.downloaded) { v -> onChange { it.copy(downloaded = v) } }
            TriFilterRow(stringResource(R.string.con_marcador), prefs.bookmarked) { v -> onChange { it.copy(bookmarked = v) } }

            Text(stringResource(R.string.ordenar_por), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChapterSort.entries.forEach { sort ->
                    FilterChip(
                        selected = prefs.sort == sort,
                        onClick = {
                            onChange {
                                if (it.sort == sort) it.copy(descending = !it.descending)
                                else it.copy(sort = sort)
                            }
                        },
                        label = {
                            val arrow = if (prefs.sort == sort) (if (prefs.descending) " ↓" else " ↑") else ""
                            Text(sort.label() + arrow)
                        },
                    )
                }
            }

            Text(stringResource(R.string.mostrar), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChapterDisplay.entries.forEach { d ->
                    FilterChip(
                        selected = prefs.display == d,
                        onClick = { onChange { it.copy(display = d) } },
                        label = { Text(if (d == ChapterDisplay.TITLE) stringResource(R.string.titulo_completo) else stringResource(R.string.numero_de_capitulo)) },
                    )
                }
            }
            // En otro orden los de un tomo no van juntos.
            if (hasTomes && prefs.sort == ChapterSort.NUMBER) {
                CheckRow(stringResource(R.string.agrupar_por_tomos), if (prefs.byVolume) TriFilter.ONLY else TriFilter.ALL) { onChange { it.copy(byVolume = !it.byVolume) } }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.restablecer)) }
                OutlinedButton(onClick = { onSetDefault(); onDismiss() }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.predeterminar), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TriFilterRow(label: String, state: TriFilter, onChange: (TriFilter) -> Unit) {
    val text = when (state) {
        TriFilter.ALL -> label
        TriFilter.ONLY -> stringResource(R.string.solo, label)
        TriFilter.EXCLUDE -> stringResource(R.string.excluir, label)
    }
    CheckRow(text, state) { onChange(state.next()) }
}

@Composable
private fun CheckRow(text: String, state: TriFilter, onClick: () -> Unit) {
    val icon = when (state) {
        TriFilter.ALL -> Icons.Default.CheckBoxOutlineBlank
        TriFilter.ONLY -> Icons.Default.CheckBox
        TriFilter.EXCLUDE -> Icons.Default.IndeterminateCheckBox
    }
    val tint = when (state) {
        TriFilter.ALL -> MaterialTheme.colorScheme.onSurfaceVariant
        TriFilter.ONLY -> MaterialTheme.colorScheme.primary
        TriFilter.EXCLUDE -> MaterialTheme.colorScheme.error
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.padding(end = 12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun ChapterSort.label() = when (this) {
    ChapterSort.NUMBER -> "Número"
    ChapterSort.UPLOAD_DATE -> "Fecha"
    ChapterSort.SOURCE -> "Servidor"
    ChapterSort.TITLE -> "Título"
}

/** Diálogo de notas libres de la serie (estilo Mihon MangaNotesScreen). */
@Composable
fun SeriesNotesDialog(
    initialNotes: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var notes by rememberSaveable(initialNotes) { mutableStateOf(initialNotes) } // girar el móvil no puede perder lo que se está escribiendo
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notas_de_la_serie)) },
        text = {
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                placeholder = { Text(stringResource(R.string.escribe_tus_notas_impresiones_o_recordatorios)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 300.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(notes); onDismiss() }) { Text(stringResource(R.string.guardar)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) }
        },
    )
}

/** Diálogo para editar metadatos de una serie local (estilo ReadEra). */
@Composable
fun EditMetadataDialog(
    series: SeriesEntity,
    onSave: (title: String, authors: String, genres: String, summary: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable(series.id) { mutableStateOf(series.title) }
    var authors by rememberSaveable(series.id) { mutableStateOf(series.authors) }
    var genres by rememberSaveable(series.id) { mutableStateOf(series.genres) }
    var summary by rememberSaveable(series.id) { mutableStateOf(series.summary.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editar_informacion)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.titulo)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(authors, { authors = it }, label = { Text(stringResource(R.string.autor_es)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(genres, { genres = it }, label = { Text(stringResource(R.string.generos_separados_por_comas)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(summary, { summary = it }, label = { Text(stringResource(R.string.sinopsis)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(title.trim().ifEmpty { series.title }, authors.trim(), genres.trim(), summary.trim()); onDismiss() },
                enabled = title.isNotBlank(),
            ) { Text(stringResource(R.string.guardar)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) }
        },
    )
}
