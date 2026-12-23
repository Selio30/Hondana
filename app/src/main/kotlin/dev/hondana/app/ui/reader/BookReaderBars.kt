@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.ReaderOrientation
import kotlinx.coroutines.delay
import org.readium.r2.shared.ExperimentalReadiumApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import dev.hondana.core.database.ChapterEntity

// Barras superior, inferior y de lectura en voz alta del lector de novela.

/** Arriba, solo lo que se lee y escucharlo: el título necesita el sitio. Lo demás está abajo, con su nombre. */
@Composable
internal fun BookTopBar(state: BookUi, onBack: () -> Unit, onIllustrations: () -> Unit, onSpeak: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.besideSystemBars().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.volver)) }
            ReaderTitle(state.series?.title.orEmpty(), state.readingDetail())
            if (state.illustrations.isNotEmpty()) {
                IconButton(onClick = onIllustrations) { Icon(Icons.Filled.PhotoLibrary, contentDescription = stringResource(R.string.ilustraciones)) }
            }
            IconButton(onClick = onSpeak) { Icon(Icons.Filled.Headphones, contentDescription = stringResource(R.string.leer_en_voz_alta)) }
        }
    }
}

/** El volumen y la sección que se está leyendo. De «No Game No Life, Vol. 5» queda «Vol. 5»: la serie ya está encima. */
internal fun BookUi.readingDetail(): String {
    val volume = chapter?.title.orEmpty().removePrefix(series?.title.orEmpty()).trim(' ', ',', ':', '·', '-', '–')
    return listOf(volume, sectionTitle.orEmpty()).filter(String::isNotBlank).distinct().joinToString(" · ")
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

/** Abajo: por dónde se va, con el avance y los volúmenes, y las herramientas con su nombre. [compact]: en una línea y sin nombres, si no hay altura. */
@Composable
internal fun BookBottomBar(
    state: BookUi,
    bookmarked: Boolean,
    compact: Boolean,
    onBookmark: () -> Unit,
    onOrientation: (ReaderOrientation) -> Unit,
    onSeek: (Double) -> Unit,
    onOpenChapter: (Long) -> Unit,
    onBrightness: (Float?) -> Unit,
    onToc: () -> Unit,
    onSearch: () -> Unit,
    onNotes: () -> Unit,
    onSettings: () -> Unit,
) {
    var brightness by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        ProgressPill(state, bookmarked, compact, onBookmark, onOrientation, onSeek, onOpenChapter)
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.besideSystemBars().navigationBarsPadding()) {
                AnimatedVisibility(brightness) { BrightnessRow(state.settings.brightness, onBrightness) }
                Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
                    Tool(Icons.AutoMirrored.Filled.List, stringResource(R.string.indice), compact, onClick = onToc)
                    Tool(Icons.Filled.Search, stringResource(R.string.buscar), compact, onClick = onSearch)
                    Tool(Icons.Filled.FormatQuote, stringResource(R.string.citas), compact, onClick = onNotes)
                    Tool(Icons.Filled.BrightnessMedium, stringResource(R.string.menu_brillo), compact, active = brightness) { brightness = !brightness }
                    Tool(Icons.Filled.TextFields, stringResource(R.string.texto), compact, onClick = onSettings)
                }
            }
        }
    }
}

@Composable
private fun ProgressPill(
    state: BookUi,
    bookmarked: Boolean,
    compact: Boolean,
    onBookmark: () -> Unit,
    onOrientation: (ReaderOrientation) -> Unit,
    onSeek: (Double) -> Unit,
    onOpenChapter: (Long) -> Unit,
) = Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shadowElevation = 6.dp,
    modifier = Modifier.fillMaxWidth().besideSystemBars().padding(horizontal = 12.dp, vertical = 8.dp),
) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    var released by remember { mutableStateOf(false) }
    LaunchedEffect(state.progression, released) {
        if (!released) return@LaunchedEffect
        delay(SEEK_SETTLE_MS)
        dragged = null
        released = false
    }
    val shown = dragged ?: state.progression.toFloat()

    @Composable
    fun Position(modifier: Modifier) = Text(positionLabel(state, shown, dragging = dragged != null), modifier, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)

    @Composable
    fun RowScope.Progress() {
        VolumeButton(Icons.Filled.SkipPrevious, stringResource(R.string.volumen_anterior), state.previous, onOpenChapter)
        Box(Modifier.weight(1f)) {
            Slider(
                value = shown.coerceIn(0f, 1f),
                onValueChange = { dragged = it; released = false },
                // Se queda donde se ha soltado hasta que la página llega allí; si no, volvería un instante a donde estaba.
                onValueChangeFinished = { dragged?.let { onSeek(it.toDouble()) }; released = true },
            )
            ChapterMarks(state.chapterMarks, Modifier.align(Alignment.BottomCenter))
        }
        VolumeButton(Icons.Filled.SkipNext, stringResource(R.string.siguiente_volumen), state.next, onOpenChapter)
    }
    if (compact) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OrientationButton(state.settings.orientation, onOrientation)
            Progress()
            Position(Modifier.padding(horizontal = 8.dp))
            BookmarkButton(bookmarked, onBookmark)
        }
    } else {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OrientationButton(state.settings.orientation, onOrientation)
                Position(Modifier.weight(1f))
                BookmarkButton(bookmarked, onBookmark)
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Progress() }
        }
    }
}

/** Página, avance y lo que falta. Al arrastrar solo se sabe a qué parte del libro se va: la página y el tiempo son los de ahora. */
@Composable
private fun positionLabel(state: BookUi, shown: Float, dragging: Boolean): String {
    val percent = "${(shown * 100).toInt()} %"
    if (dragging) return percent
    val page = if (state.currentPage != null && state.totalPages != null) stringResource(R.string.de, state.currentPage, state.totalPages) else null
    return listOfNotNull(page, percent, state.remainingMinutes?.let { timeLeft(it) }).joinToString(" · ")
}

@Composable
private fun VolumeButton(icon: ImageVector, label: String, volume: ChapterEntity?, onOpen: (Long) -> Unit) =
    IconButton(onClick = { volume?.let { onOpen(it.id) } }, enabled = volume != null, modifier = Modifier.size(44.dp)) { Icon(icon, label) }

@Composable
private fun BookmarkButton(bookmarked: Boolean, onBookmark: () -> Unit) = IconButton(onClick = onBookmark, modifier = Modifier.size(44.dp)) {
    Icon(
        if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
        if (bookmarked) stringResource(R.string.quitar_marcador) else stringResource(R.string.anadir_marcador),
        tint = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        modifier = Modifier.size(22.dp),
    )
}

/** Dónde empieza cada capítulo, bajo la barra de avance. */
@Composable
private fun ChapterMarks(marks: List<Float>, modifier: Modifier) {
    if (marks.isEmpty()) return
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
    Canvas(modifier.fillMaxWidth().height(8.dp).padding(horizontal = 10.dp)) {
        for (m in marks) drawCircle(color, radius = 2.5f, center = Offset(size.width * m, size.height / 2f))
    }
}

@Composable
private fun OrientationButton(orientation: ReaderOrientation, onOrientation: (ReaderOrientation) -> Unit) = Box {
    var menu by remember { mutableStateOf(false) }
    IconButton(onClick = { menu = true }, modifier = Modifier.size(44.dp)) {
        Icon(
            Icons.Default.ScreenRotation,
            stringResource(R.string.orientacion),
            tint = if (orientation != ReaderOrientation.FREE) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            modifier = Modifier.size(22.dp),
        )
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        ReaderOrientation.entries.forEach { o ->
            DropdownMenuItem(
                text = { Text(if (o == orientation) "✓ ${o.label()}" else o.label()) },
                onClick = { menu = false; onOrientation(o) },
            )
        }
    }
}

/** Brillo de la pantalla mientras se lee; en «Auto», el del móvil. */
@Composable
private fun BrightnessRow(brightness: Float?, onBrightness: (Float?) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp, top = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    FilterChip(
        selected = brightness == null,
        onClick = { onBrightness(if (brightness == null) 0.5f else null) },
        label = { Text(stringResource(R.string.auto)) },
        leadingIcon = { Icon(Icons.Default.BrightnessAuto, null, Modifier.size(18.dp)) },
    )
    Slider(value = brightness ?: 0.5f, onValueChange = { onBrightness(it) }, modifier = Modifier.weight(1f))
}

/** Herramienta del menú. [active]: está abierta. */
@Composable
private fun RowScope.Tool(icon: ImageVector, label: String, compact: Boolean, active: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier.size(width = 56.dp, height = 32.dp).clip(CircleShape).background(if (active) scheme.secondaryContainer else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, if (compact) label else null, tint = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant) }
        if (!compact) Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Lo que tarda el libro en ir a donde se ha soltado la barra. */
private const val SEEK_SETTLE_MS = 600L
