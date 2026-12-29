package dev.hondana.app.ui.series

import android.content.res.Resources
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalResources
import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.BookProgress
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.data.TrackProgress
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import dev.hondana.app.ui.components.chapterNumber
import dev.hondana.app.ui.components.label
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.model.PublicationStatus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import dev.hondana.core.model.ChapterFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

// Fila de capítulo, botón de descarga y acciones rápidas de la ficha.

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterRow(
    modifier: Modifier,
    chapter: ChapterEntity,
    /** Es por donde se va leyendo la serie. */
    isNext: Boolean,
    display: ChapterDisplay,
    download: DownloadState?,
    selected: Boolean,
    swipeStart: SwipeAction,
    swipeEnd: SwipeAction,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleBookmark: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
    /** Va debajo de la cabecera de su tomo, así que no hace falta decir cuál es. */
    inTome: Boolean = false,
) {
    fun triggerSwipe(action: SwipeAction) {
        when (action) {
            SwipeAction.BOOKMARK -> onToggleBookmark()
            SwipeAction.MARK_READ -> onToggleRead()
            SwipeAction.DOWNLOAD -> {
                if (chapter.sourceId != LocalLibrary.SOURCE_ID && chapter.downloadedPath == null) onDownload()
            }
            SwipeAction.OFF -> Unit
        }
    }

    // El estado se queda con la primera función que recibe: tiene que llamar a la de ahora, o el segundo deslizamiento repetiría lo que
    // hizo el primero en vez de deshacerlo. Y la llama varias veces mientras se arrastra: cuenta una, hasta que la fila vuelve a su sitio.
    var acted by remember { mutableStateOf(false) }
    val swiped by rememberUpdatedState { target: SwipeToDismissBoxValue ->
        when (target) {
            SwipeToDismissBoxValue.StartToEnd -> triggerSwipe(swipeStart)
            SwipeToDismissBoxValue.EndToStart -> triggerSwipe(swipeEnd)
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { target ->
            if (target != SwipeToDismissBoxValue.Settled && !acted) {
                acted = true
                swiped(target)
            }
            false
        },
    )
    LaunchedEffect(dismissState) {
        snapshotFlow { dismissState.dismissDirection == SwipeToDismissBoxValue.Settled }.collect { if (it) acted = false }
    }

    val rowContent: @Composable () -> Unit = {
        val scheme = MaterialTheme.colorScheme
        Box(Modifier.background(if (selected) scheme.primaryContainer else scheme.surfaceContainer)) {
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(onClick = onOpen, onClickLabel = stringResource(R.string.leer), onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.mas_opciones))
                    .heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                    .alpha(if (chapter.isRead) 0.5f else 1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isNext) Icon(Icons.Default.PlayArrow, stringResource(R.string.por_donde_vas), Modifier.padding(end = 4.dp).size(18.dp), tint = scheme.primary)
                        if (chapter.bookmarked) Icon(Icons.Default.Bookmark, stringResource(R.string.marcado), Modifier.padding(end = 4.dp).size(16.dp), tint = scheme.primary)
                        Text(
                            chapter.label(byNumber = display == ChapterDisplay.NUMBER),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (chapter.isRead) null else FontWeight.Medium,
                            color = if (isNext) scheme.primary else Color.Unspecified,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    chapterDetail(chapter, withVolume = !inTome)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    val progress = chapter.fractionRead()
                    if (!chapter.isRead && progress > 0f) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth(0.7f),
                            drawStopIndicator = { },
                        )
                    }
                }
                if (chapter.sourceId != LocalLibrary.SOURCE_ID && (chapter.onServer || chapter.downloadedPath != null)) {
                    DownloadButton(chapter.downloadedPath != null, download, onDownload, onCancelDownload, onDeleteDownload)
                }
                IconButton(onClick = onToggleRead) {
                    Icon(
                        if (chapter.isRead) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        if (chapter.isRead) stringResource(R.string.marcar_como_no_leido) else stringResource(R.string.marcar_como_leido),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (swipeStart == SwipeAction.OFF && swipeEnd == SwipeAction.OFF) {
        Box(modifier) { rowContent() }
    } else {
        SwipeToDismissBox(
            state = dismissState,
            modifier = modifier,
            enableDismissFromStartToEnd = swipeStart != SwipeAction.OFF,
            enableDismissFromEndToStart = swipeEnd != SwipeAction.OFF,
            backgroundContent = {
                val dir = dismissState.dismissDirection
                val action = if (dir == SwipeToDismissBoxValue.StartToEnd) swipeStart else swipeEnd
                val bg = when (action) {
                    SwipeAction.BOOKMARK -> MaterialTheme.colorScheme.primaryContainer
                    SwipeAction.MARK_READ -> MaterialTheme.colorScheme.tertiaryContainer
                    SwipeAction.DOWNLOAD -> MaterialTheme.colorScheme.secondaryContainer
                    SwipeAction.OFF -> Color.Transparent
                }
                val icon = when (action) {
                    SwipeAction.BOOKMARK -> if (chapter.bookmarked) Icons.Outlined.BookmarkBorder else Icons.Default.Bookmark
                    SwipeAction.MARK_READ -> if (chapter.isRead) Icons.Outlined.CheckCircle else Icons.Filled.CheckCircle
                    SwipeAction.DOWNLOAD -> Icons.Outlined.Download
                    SwipeAction.OFF -> null
                }
                Box(
                    Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp),
                    contentAlignment = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    if (icon != null) Icon(icon, null)
                }
            },
            content = { rowContent() },
        )
    }
}

/** Cabecera de un tomo: al tocarla se ven o se esconden sus capítulos. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TomeRow(
    modifier: Modifier,
    tome: TomeHeader,
    /** Con hueco para la portada, aunque este no la tenga: la tiene algún otro de la serie. */
    withCover: Boolean,
    /** Por él se va leyendo la serie. */
    isNext: Boolean,
    open: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val name = tomeName(tome.volume, LocalResources.current)
    val chapters = if (tome.first == tome.last) stringResource(R.string.cap_n, chapterNumber(tome.first)) else stringResource(R.string.cap_a, chapterNumber(tome.first), chapterNumber(tome.last))
    val read = when (tome.read) {
        0 -> null
        tome.total -> stringResource(R.string.leido)
        else -> stringResource(R.string.x_de_y_leidos, tome.read, tome.total)
    }
    val toggle = stringResource(if (open) R.string.contraer else R.string.expandir)
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "flecha")
    Row(
        modifier.background(if (selected) scheme.primaryContainer else scheme.surfaceContainerHigh)
            .combinedClickable(onClick = onClick, onClickLabel = toggle, onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.seleccionar_tomo))
            .heightIn(min = 64.dp).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).alpha(if (tome.read == tome.total) 0.5f else 1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (withCover) Cover(tome.cover, name, Modifier.size(width = 36.dp, height = 52.dp), SMALL_COVER_SHAPE, decorative = true)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isNext) Icon(Icons.Default.PlayArrow, stringResource(R.string.por_donde_vas), Modifier.padding(end = 4.dp).size(18.dp), tint = scheme.primary)
                    Text(name, style = MaterialTheme.typography.titleMedium, color = if (isNext) scheme.primary else Color.Unspecified, maxLines = 1)
                    if (tome.isApproximate) {
                        Text(stringResource(R.string.aprox), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                Text(listOfNotNull(chapters, read).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onToggle) { Icon(Icons.Default.ExpandMore, toggle, Modifier.rotate(turn), tint = scheme.onSurfaceVariant) }
    }
}

internal fun tomeName(volume: Int, resources: Resources): String = if (volume == TomeHeader.NONE) resources.getString(R.string.sin_tomo) else resources.getString(R.string.tomo, volume)

/** Icono de descarga del capítulo: descargar, progreso (toca para cancelar), descargado o error. */
@Composable
internal fun DownloadButton(
    downloaded: Boolean,
    state: DownloadState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Box {
        when {
            downloaded -> IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.DownloadDone, stringResource(R.string.descargado), tint = MaterialTheme.colorScheme.primary)
            }
            state is DownloadState.Running -> IconButton(onClick = onCancel) {
                CircularProgressIndicator(progress = { state.progress }, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            }
            state == DownloadState.Queued -> IconButton(onClick = onCancel) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            }
            state is DownloadState.Failed -> IconButton(onClick = onDownload) {
                Icon(Icons.Outlined.ErrorOutline, stringResource(R.string.error_al_descargar_reintentar), tint = MaterialTheme.colorScheme.error)
            }
            else -> IconButton(onClick = onDownload) { Icon(Icons.Outlined.Download, stringResource(R.string.descargar)) }
        }
        DropdownMenu(expanded = confirmDelete, onDismissRequest = { confirmDelete = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.borrar_descarga)) }, onClick = { confirmDelete = false; onDelete() })
        }
    }
}

internal fun PublicationStatus.label() = when (this) {
    PublicationStatus.ONGOING -> "En publicación"
    PublicationStatus.COMPLETED, PublicationStatus.ENDED -> "Finalizada"
    PublicationStatus.HIATUS -> "En pausa"
    PublicationStatus.CANCELLED -> "Cancelada"
    PublicationStatus.UNKNOWN -> ""
}

/** Debajo del título: el volumen, por dónde se quedó o cuántas páginas tiene, y cuándo salió. Null si no hay nada que contar. */
@Composable
private fun chapterDetail(chapter: ChapterEntity, withVolume: Boolean): String? {
    val pages = chapter.pageCount ?: 0
    return listOfNotNull(
        when {
            !withVolume -> null
            TrackProgress.isRealVolume(chapter.volume) || chapter.volume == 0f -> stringResource(R.string.vol, chapterNumber(chapter.volume ?: 0f))
            chapter.volume != null -> stringResource(R.string.extra)
            else -> null
        },
        when {
            chapter.isRead -> stringResource(R.string.leido)
            // En los EPUB el servidor cuenta archivos, no páginas.
            chapter.format == ChapterFormat.EPUB -> chapter.fractionRead().takeIf { it > 0f }?.let { "${(it * 100).roundToInt().coerceIn(1, 99)} %" }
            chapter.lastPageRead > 0 -> stringResource(R.string.pagina, chapter.lastPageRead) + if (pages > 0) "/$pages" else ""
            pages > 0 -> pluralStringResource(R.plurals.x_paginas, pages, pages)
            else -> null
        },
        // La de los archivos propios es la del día en que se importaron.
        chapter.uploadedAtEpochMs?.takeIf { it > 0 && chapter.sourceId != LocalLibrary.SOURCE_ID }
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().format(CHAPTER_DATE) },
    ).joinToString(" · ").takeIf { it.isNotEmpty() }
}

/** Lo que se lleva leído del capítulo, de 0 a 1. */
internal fun ChapterEntity.fractionRead(): Float = when {
    format == ChapterFormat.EPUB -> BookProgress.fraction(locator, lastPageRead, pageCount).toFloat()
    else -> pageCount?.takeIf { it > 0 }?.let { (lastPageRead.toFloat() / it).coerceIn(0f, 1f) } ?: 0f
}

private val CHAPTER_DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
