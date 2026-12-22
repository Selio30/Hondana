package dev.hondana.app.ui.series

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
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.data.TrackProgress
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
    onMarkPrevious: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteDownload: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }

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

    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { target ->
            when (target) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    if (swipeStart != SwipeAction.OFF) triggerSwipe(swipeStart)
                    false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    if (swipeEnd != SwipeAction.OFF) triggerSwipe(swipeEnd)
                    false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )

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
                        val label = if (display == ChapterDisplay.NUMBER && chapter.number > 0f) {
                            stringResource(R.string.capitulo, if (chapter.number % 1f == 0f) chapter.number.toInt() else chapter.number)
                        } else chapter.title
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (chapter.isRead) null else FontWeight.Medium,
                            color = if (isNext) scheme.primary else Color.Unspecified,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    chapterDetail(chapter)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    val pages = chapter.pageCount ?: 0
                    if (!chapter.isRead && chapter.lastPageRead > 0 && pages > 0) {
                        LinearProgressIndicator(
                            progress = { chapter.lastPageRead.toFloat() / pages },
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth(0.7f),
                            drawStopIndicator = { },
                        )
                    }
                }
                if (chapter.sourceId != LocalLibrary.SOURCE_ID) {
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
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.marcar_anteriores_como_leidos)) }, onClick = { menu = false; onMarkPrevious() })
                DropdownMenuItem(
                    text = { Text(if (chapter.bookmarked) stringResource(R.string.quitar_marcador) else stringResource(R.string.anadir_marcador)) },
                    onClick = { menu = false; onToggleBookmark() },
                )
                DropdownMenuItem(
                    text = { Text(if (chapter.isRead) stringResource(R.string.marcar_como_no_leido) else stringResource(R.string.marcar_como_leido)) },
                    onClick = { menu = false; onToggleRead() },
                )
                if (chapter.sourceId != LocalLibrary.SOURCE_ID) {
                    if (chapter.downloadedPath != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.borrar_descarga)) }, onClick = { menu = false; onDeleteDownload() })
                    } else if (download == null || download is DownloadState.Failed) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.descargar)) }, onClick = { menu = false; onDownload() })
                    }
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
    PublicationStatus.COMPLETED -> "Finalizada"
    PublicationStatus.HIATUS -> "En pausa"
    PublicationStatus.CANCELLED -> "Cancelada"
    PublicationStatus.UNKNOWN -> ""
}

/** Debajo del título: el volumen, por dónde se quedó o cuántas páginas tiene, y cuándo salió. Null si no hay nada que contar. */
@Composable
private fun chapterDetail(chapter: ChapterEntity): String? {
    val pages = chapter.pageCount ?: 0
    return listOfNotNull(
        when {
            TrackProgress.isRealVolume(chapter.volume) -> stringResource(R.string.vol, chapter.volume!!.toInt())
            chapter.volume != null -> stringResource(R.string.extra)
            else -> null
        },
        when {
            chapter.isRead -> stringResource(R.string.leido)
            chapter.lastPageRead > 0 -> stringResource(R.string.pagina, chapter.lastPageRead) + if (pages > 0) "/$pages" else ""
            // En los EPUB el servidor cuenta archivos, no páginas.
            pages > 0 && chapter.format != ChapterFormat.EPUB -> pluralStringResource(R.plurals.x_paginas, pages, pages)
            else -> null
        },
        // La de los archivos propios es la del día en que se importaron.
        chapter.uploadedAtEpochMs?.takeIf { it > 0 && chapter.sourceId != LocalLibrary.SOURCE_ID }
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().format(CHAPTER_DATE) },
    ).joinToString(" · ").takeIf { it.isNotEmpty() }
}

private val CHAPTER_DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
