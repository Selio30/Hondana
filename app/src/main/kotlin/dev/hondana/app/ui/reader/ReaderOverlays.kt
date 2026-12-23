package dev.hondana.app.ui.reader

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.ReaderOrientation
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.core.model.ReadingMode
import kotlin.math.roundToInt

// Capas sobre el lector de manga: barras, menú de página y navegador rápido.

internal enum class PageAction { SAVE, SHARE, COPY, COVER }

@Composable
internal fun PageMenu(page: ReaderItem.Page, onDismiss: () -> Unit, onAction: (PageAction) -> Unit) {
    HondanaSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(stringResource(R.string.pagina, page.index + 1), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            listOf(
                Triple(PageAction.SAVE, Icons.Default.Download, stringResource(R.string.guardar_en_el_movil)),
                Triple(PageAction.SHARE, Icons.Default.Share, stringResource(R.string.compartir)),
                Triple(PageAction.COPY, Icons.Default.ContentCopy, stringResource(R.string.copiar_imagen)),
                Triple(PageAction.COVER, Icons.Default.Image, stringResource(R.string.usar_como_portada_de_la_serie)),
            ).forEach { (action, icon, label) ->
                ListItem(
                    headlineContent = { Text(label) },
                    leadingContent = { Icon(icon, null) },
                    modifier = Modifier.clickable { onAction(action) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

/** Navegador vertical rápido en el borde izquierdo o derecho (estilo Mihon webtoon). */
@Composable
internal fun VerticalQuickNav(
    progress: Float,
    onLeft: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier,
) {
    var height by remember { mutableIntStateOf(1) }
    val seek by rememberUpdatedState(onSeek)
    Box(
        modifier
            .width(26.dp)
            .fillMaxHeight(0.55f)
            .padding(horizontal = 6.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.25f))
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    seek((change.position.y / height).coerceIn(0f, 1f))
                }
            },
        contentAlignment = if (onLeft) Alignment.TopStart else Alignment.TopEnd,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(24.dp)
                .graphicsLayer { translationY = (progress.coerceIn(0f, 1f) * (height - 24.dp.toPx()).coerceAtLeast(0f)) }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)),
        )
    }
}

@Composable
internal fun MangaTopBar(
    state: ReaderUi,
    autoScroll: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onToggleAutoScroll: () -> Unit,
) {
    val bookmarked = state.currentChapter?.bookmarked == true
    // Surface, y no solo un fondo: así lo que se toca en la barra no llega a la página de debajo.
    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.besideSystemBars().statusBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) }
            ReaderTitle(state.series?.title.orEmpty(), state.currentChapter?.title.orEmpty())
            IconButton(onClick = onToggleAutoScroll) {
                Icon(
                    if (autoScroll) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (autoScroll) stringResource(R.string.pausar_desplazamiento_automatico) else stringResource(R.string.desplazamiento_automatico),
                    tint = if (autoScroll) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            IconButton(onClick = onBookmark) {
                Icon(
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    if (bookmarked) stringResource(R.string.quitar_marcador) else stringResource(R.string.marcar_capitulo),
                    tint = if (bookmarked) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
        }
    }
}

@Composable
internal fun BottomOverlay(
    state: ReaderUi,
    nextOnLeft: Boolean,
    onOpenChapter: (Long) -> Unit,
    onMode: (ReadingMode) -> Unit,
    onOrientation: (ReaderOrientation) -> Unit,
    onToggleCrop: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val jump = LocalSliderJump.value
    val current = state.current
    val chapterId = current?.chapterId ?: return
    val range = state.pageRange(chapterId)
    val prev = state.previousChapter
    val next = state.nextChapter

    Column(Modifier.fillMaxWidth()) {
        // Píldora flotante del deslizador de páginas
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            shape = CircleShape,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth().besideSystemBars().padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { (if (nextOnLeft) next else prev)?.let { onOpenChapter(it.id) } },
                    enabled = (if (nextOnLeft) next else prev) != null,
                ) { Icon(Icons.Default.SkipPrevious, stringResource(if (nextOnLeft) R.string.siguiente else R.string.anterior)) }
                if (!range.isEmpty() && range.last > range.first) {
                    var dragging by remember { mutableStateOf<Float?>(null) }
                    val pos = (state.currentIndex - range.first).coerceIn(0, range.last - range.first).toFloat()
                    val pageNum = dragging?.let { it.roundToInt() + 1 } ?: (current as? ReaderItem.Page)?.let { it.index + 1 } ?: (range.last - range.first + 1)
                    val totalNum = (current as? ReaderItem.Page)?.total ?: (range.last - range.first + 1)
                    // De derecha a izquierda se da la vuelta todo: la página por la que se va, junto al extremo por el que se empieza.
                    CompositionLocalProvider(LocalLayoutDirection provides if (nextOnLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text("$pageNum", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 4.dp))
                            Slider(
                                value = dragging ?: pos,
                                onValueChange = { dragging = it },
                                onValueChangeFinished = {
                                    dragging?.let { jump?.invoke(range.first + it.roundToInt()) }
                                    dragging = null
                                },
                                valueRange = 0f..(range.last - range.first).toFloat(),
                                modifier = Modifier.weight(1f),
                            )
                            Text("$totalNum", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                IconButton(
                    onClick = { (if (nextOnLeft) prev else next)?.let { onOpenChapter(it.id) } },
                    enabled = (if (nextOnLeft) prev else next) != null,
                ) { Icon(Icons.Default.SkipNext, stringResource(if (nextOnLeft) R.string.anterior else R.string.siguiente)) }
            }
        }

        // Barra inferior de 4 accesos rápidos (estilo Mihon)
        Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().besideSystemBars().navigationBarsPadding().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Box {
                    var modeMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { modeMenu = true }) { Icon(Icons.Default.SwapHoriz, stringResource(R.string.modo_de_lectura)) }
                    DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                        ReadingMode.entries.forEach { m ->
                            DropdownMenuItem(
                                text = { Text(if (m == state.mode) "✓ ${m.label()}" else m.label()) },
                                onClick = { modeMenu = false; onMode(m) },
                            )
                        }
                    }
                }
                Box {
                    var oriMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { oriMenu = true }) {
                        Icon(
                            Icons.Default.ScreenRotation,
                            stringResource(R.string.orientacion),
                            tint = if (state.settings.orientation != ReaderOrientation.FREE) MaterialTheme.colorScheme.primary else LocalContentColor.current,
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
                IconButton(onClick = onToggleCrop) {
                    Icon(
                        Icons.Default.Crop,
                        stringResource(R.string.recortar_bordes),
                        tint = if (state.settings.cropBorders) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, stringResource(R.string.ajustes_del_lector)) }
            }
        }
    }
}

internal object LocalSliderJump {
    var value: ((Int) -> Unit)? = null
}

@Composable
internal fun SliderJump(@Suppress("UNUSED_PARAMETER") state: ReaderUi, jump: (Int) -> Unit) {
    DisposableEffect(jump) {
        LocalSliderJump.value = jump
        onDispose { if (LocalSliderJump.value === jump) LocalSliderJump.value = null }
    }
}

// ---------- Modos de lectura ----------
