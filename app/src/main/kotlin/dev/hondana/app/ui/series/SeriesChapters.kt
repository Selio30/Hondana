package dev.hondana.app.ui.series

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.ChapterDisplay
import dev.hondana.app.data.DownloadState
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.data.TrackProgress
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.model.PublicationStatus

// Fila de capítulo, botón de descarga y acciones rápidas de la ficha.

@Composable
internal fun ActionButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .width(64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterRow(
    chapter: ChapterEntity,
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
        Box(Modifier.background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface)) {
            ListItem(
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!chapter.isRead) {
                            Box(
                                Modifier
                                    .padding(end = 6.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        if (chapter.bookmarked) {
                            Icon(
                                Icons.Default.Bookmark,
                                contentDescription = stringResource(R.string.marcado),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 4.dp).size(15.dp),
                            )
                        }
                        val label = if (display == ChapterDisplay.NUMBER && chapter.number > 0f) {
                            stringResource(R.string.capitulo) + if (chapter.number % 1f == 0f) chapter.number.toInt() else chapter.number
                        } else chapter.title
                        Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                },
                supportingContent = {
                    val vol = when {
                        TrackProgress.isRealVolume(chapter.volume) -> stringResource(R.string.vol, chapter.volume!!.toInt())
                        chapter.volume != null -> stringResource(R.string.extra)
                        else -> ""
                    }
                    val progress = when {
                        chapter.isRead -> stringResource(R.string.leido)
                        chapter.lastPageRead > 0 -> stringResource(R.string.pagina, chapter.lastPageRead) + (chapter.pageCount?.let { "/$it" } ?: "")
                        else -> ""
                    }
                    Text("$vol$progress")
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (chapter.sourceId != LocalLibrary.SOURCE_ID) {
                            DownloadButton(chapter.downloadedPath != null, download, onDownload, onCancelDownload, onDeleteDownload)
                        }
                        IconButton(onClick = onToggleRead) {
                            Icon(
                                if (chapter.isRead) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                if (chapter.isRead) stringResource(R.string.marcar_como_no_leido) else stringResource(R.string.marcar_como_leido),
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(onClick = onOpen, onClickLabel = stringResource(R.string.leer), onLongClick = onLongClick, onLongClickLabel = stringResource(R.string.mas_opciones))
                    .alpha(if (chapter.isRead) 0.5f else 1f),
            )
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
        rowContent()
    } else {
        SwipeToDismissBox(
            state = dismissState,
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
