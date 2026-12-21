@file:OptIn(ExperimentalMaterial3Api::class)

package dev.hondana.app.ui.series

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.hondana.app.data.trackStatus
import dev.hondana.app.data.TrackRepository
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus

/** Tarjeta del tracker (MyAnimeList o AniList) en la ficha de serie: vincular, ver y cambiar estado, nota y progreso. */
@Composable
fun TrackSection(link: TrackLinkEntity?, ui: TrackUi, onLink: () -> Unit, vm: SeriesViewModel) {
    if (!ui.loggedIn) return
    val name = ui.available.firstOrNull { it.first == ui.selected }?.second ?: ui.selected
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (ui.available.size > 1) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                ui.available.forEachIndexed { i, (id, label) ->
                    SegmentedButton(
                        selected = id == ui.selected,
                        onClick = { vm.selectTracker(id) },
                        shape = SegmentedButtonDefaults.itemShape(i, ui.available.size),
                    ) { Text(label) }
                }
            }
        }
        if (link == null) {
            OutlinedButton(onClick = onLink, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.vincular_con, name))
            }
        } else {
            LinkedCard(link, name, ui, vm)
        }
        ui.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp).clickable { vm.clearTrackMessage() })
        }
    }
}

@Composable
private fun LinkedCard(link: TrackLinkEntity, name: String, ui: TrackUi, vm: SeriesViewModel) {
    val context = LocalContext.current
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(link.title.ifBlank { "#${link.remoteId}" }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (ui.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(4.dp))
            Text(progressLabel(link), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip(link.trackStatus(), enabled = !ui.busy, onSelect = vm::setTrackStatus)
                ScoreChip(link.score, enabled = !ui.busy, onSelect = vm::setTrackScore)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = vm::syncTrack, enabled = !ui.busy) { Text(stringResource(R.string.sincronizar)) }
                TextButton(onClick = {
                    runCatchingCancellable { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(webUrl(link))) }
                }) { Text(stringResource(R.string.ver_en, name)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = vm::unlink, enabled = !ui.busy) { Text(stringResource(R.string.desvincular), maxLines = 1, softWrap = false) }
            }
        }
    }
}

private fun webUrl(link: TrackLinkEntity): String = when (link.tracker) {
    TrackRepository.ANILIST -> "https://anilist.co/manga/${link.remoteId}"
    else -> "https://myanimelist.net/manga/${link.remoteId}"
}

private fun progressLabel(link: TrackLinkEntity): String {
    val parts = buildList {
        if (link.volumesRead > 0 || (link.totalVolumes ?: 0) > 0) add("Vol. ${link.volumesRead}/${link.totalVolumes ?: "?"}")
        if (link.chaptersRead > 0 || (link.totalChapters ?: 0) > 0) add("Cap. ${link.chaptersRead}/${link.totalChapters ?: "?"}")
    }
    return parts.joinToString(" · ").ifEmpty { "Sin progreso" }
}

@Composable
private fun StatusChip(status: TrackStatus, enabled: Boolean, onSelect: (TrackStatus) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, enabled = enabled, label = { Text(status.label()) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            TrackStatus.entries.filter { it != TrackStatus.NOT_IN_LIST }.forEach { s ->
                DropdownMenuItem(text = { Text(s.label()) }, onClick = { open = false; onSelect(s) })
            }
        }
    }
}

@Composable
private fun ScoreChip(score: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(onClick = { open = true }, enabled = enabled, label = { Text(if (score > 0) "★ $score" else stringResource(R.string.sin_nota)) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            (10 downTo 0).forEach { s ->
                DropdownMenuItem(text = { Text(if (s > 0) "★ $s" else stringResource(R.string.sin_nota)) }, onClick = { open = false; onSelect(s) })
            }
        }
    }
}

fun TrackStatus.label() = when (this) {
    TrackStatus.READING -> "Leyendo"
    TrackStatus.COMPLETED -> "Completado"
    TrackStatus.ON_HOLD -> "En pausa"
    TrackStatus.DROPPED -> "Abandonado"
    TrackStatus.PLAN_TO_READ -> "Pendiente"
    TrackStatus.NOT_IN_LIST -> "No está en tu lista"
}

/** Buscador de MAL para elegir la entrada que corresponde a la serie. */
@Composable
fun TrackSearchSheet(ui: TrackUi, onSearch: (String) -> Unit, onSelect: (TrackSearchResult) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf(ui.query) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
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
        AsyncImage(
            result.coverUrl,
            null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(48.dp).height(72.dp).clip(RoundedCornerShape(4.dp)),
        )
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
