@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.ReaderOrientation
import org.readium.r2.shared.ExperimentalReadiumApi

// Barras superior, inferior y de lectura en voz alta del lector de novela.

@Composable
internal fun BookTopBar(
    state: BookUi,
    brightness: Float?,
    onBack: () -> Unit,
    onBrightness: (Float?) -> Unit,
    onSpeak: () -> Unit,
    onIllustrations: () -> Unit,
    onToc: () -> Unit,
    onSettings: () -> Unit,
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onNotes: () -> Unit,
    onSearch: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.volver)) }
                Column(Modifier.weight(1f)) {
                    Text(state.series?.title.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val pageStr = if (state.currentPage != null && state.totalPages != null) " · ${state.currentPage}/${state.totalPages}" else ""
                    Text((state.sectionTitle ?: state.chapter?.title.orEmpty()) + pageStr, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (state.illustrations.isNotEmpty()) {
                    IconButton(onClick = onIllustrations) { Icon(Icons.Filled.PhotoLibrary, contentDescription = stringResource(R.string.ilustraciones)) }
                }
                IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.buscar)) }
                IconButton(onClick = onSpeak) { Icon(Icons.Filled.Headphones, contentDescription = stringResource(R.string.leer_en_voz_alta)) }
                IconButton(onClick = onToc) { Icon(Icons.AutoMirrored.Filled.List, contentDescription = stringResource(R.string.indice)) }
                IconButton(onClick = onNotes) { Icon(Icons.Filled.FormatQuote, contentDescription = stringResource(R.string.citas_y_marcadores)) }
                IconButton(onClick = onSettings) { Icon(Icons.Filled.TextFields, contentDescription = stringResource(R.string.ajustes_de_lectura)) }
            }
            // Barra de brillo rápida estilo ReadEra con botón Auto
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { onBrightness(if (brightness == null) 0.5f else null) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Default.BrightnessAuto,
                        stringResource(R.string.brillo_automatico),
                        tint = if (brightness == null) MaterialTheme.colorScheme.primary else LocalContentColor.current.copy(alpha = 0.5f),
                        modifier = Modifier.size(20.dp),
                    )
                }
                Slider(
                    value = brightness ?: 0.5f,
                    onValueChange = { onBrightness(it) },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
internal fun SpeechBar(
    speech: SpeechUi,
    modifier: Modifier,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onSpeed: () -> Unit,
    onSleepTimer: (SleepTimer) -> Unit,
    onVoice: () -> Unit,
    onStop: () -> Unit,
) {
    var timerMenu by remember { mutableStateOf(false) }
    val button = Modifier.size(44.dp) // con el temporizador en marcha caben justos
    Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp, shadowElevation = 6.dp, modifier = modifier) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious, modifier = button) { Icon(Icons.Filled.FastRewind, stringResource(R.string.frase_anterior)) }
            IconButton(onClick = onToggle, modifier = button) {
                Icon(if (speech.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (speech.playing) stringResource(R.string.pausar) else stringResource(R.string.seguir))
            }
            IconButton(onClick = onNext, modifier = button) { Icon(Icons.Filled.FastForward, stringResource(R.string.frase_siguiente)) }
            TextButton(onClick = onSpeed) { Text("${speedLabel(speech.speed)}×") }
            Box {
                IconButton(onClick = { timerMenu = true }, modifier = button) {
                    Icon(
                        Icons.Default.Timer,
                        stringResource(R.string.temporizador),
                        tint = if (speech.sleepTimer != SleepTimer.OFF) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                DropdownMenu(expanded = timerMenu, onDismissRequest = { timerMenu = false }) {
                    SleepTimer.entries.forEach { t ->
                        DropdownMenuItem(
                            text = { Text(if (t == speech.sleepTimer) "✓ ${t.label}" else t.label) },
                            onClick = { timerMenu = false; onSleepTimer(t) },
                        )
                    }
                }
            }
            speech.sleepRemainingSec?.let { sec ->
                Text(
                    stringResource(R.string.d_02d).format(sec / 60, sec % 60),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            IconButton(onClick = onVoice, modifier = button) { Icon(Icons.Default.RecordVoiceOver, stringResource(R.string.voz)) }
            IconButton(onClick = onStop, modifier = button) { Icon(Icons.Filled.Close, stringResource(R.string.parar)) }
        }
    }
}

/** Vuelve a la página desde la que se saltó (enlace, búsqueda, índice, cita o barra de progreso). */
@Composable
internal fun ReturnPill(page: Int?, onReturn: () -> Unit, onStay: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onReturn, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
                Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (page != null) stringResource(R.string.volver_a_la_pagina, page) else stringResource(R.string.volver_a_donde_estabas))
            }
            IconButton(onClick = onStay) { Icon(Icons.Default.Close, stringResource(R.string.quedarme_aqui), Modifier.size(20.dp)) }
        }
    }
}

@Composable
internal fun BottomBar(
    state: BookUi,
    bookmarked: Boolean,
    onBookmark: () -> Unit,
    onOrientation: (ReaderOrientation) -> Unit,
    onSeek: (Double) -> Unit,
    onOpenChapter: (Long) -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging) value else state.progression.toFloat()
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val page = if (state.currentPage != null && state.totalPages != null) stringResource(R.string.de, state.currentPage, state.totalPages) else null
                Text(
                    listOfNotNull(page, "${(shown * 100).toInt()} %").joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    var oriMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { oriMenu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.ScreenRotation,
                            stringResource(R.string.orientacion),
                            tint = if (state.settings.orientation != ReaderOrientation.FREE) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(expanded = oriMenu, onDismissRequest = { oriMenu = false }) {
                        ReaderOrientation.entries.forEach { o ->
                            DropdownMenuItem(
                                text = { Text(if (o == state.settings.orientation) "✓ ${o.label()}" else o.label()) },
                                onClick = { oriMenu = false; onOrientation(o) },
                            )
                        }
                    }
                }
                IconButton(onClick = onBookmark, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        stringResource(R.string.marcador),
                        tint = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Box(Modifier.fillMaxWidth()) {
                Slider(
                    value = shown.coerceIn(0f, 1f),
                    onValueChange = { dragging = true; value = it },
                    onValueChangeFinished = { dragging = false; onSeek(value.toDouble()) },
                )
                if (state.chapterMarks.isNotEmpty()) {
                    val markColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    Canvas(Modifier.fillMaxWidth().height(8.dp).align(Alignment.BottomCenter).padding(horizontal = 10.dp)) {
                        for (m in state.chapterMarks) {
                            drawCircle(markColor, radius = 2.5f, center = Offset(size.width * m, size.height / 2f))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { state.previous?.let { onOpenChapter(it.id) } }, enabled = state.previous != null) {
                    Text(stringResource(R.string.volumen_anterior))
                }
                TextButton(onClick = { state.next?.let { onOpenChapter(it.id) } }, enabled = state.next != null) {
                    Text(stringResource(R.string.siguiente_volumen))
                }
            }
        }
    }
}
