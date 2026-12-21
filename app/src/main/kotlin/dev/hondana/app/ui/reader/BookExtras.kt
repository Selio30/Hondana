@file:OptIn(ExperimentalMaterial3Api::class)

package dev.hondana.app.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.Quotes
import dev.hondana.core.database.AnnotationEntity
import org.readium.r2.shared.publication.Locator

/** Colores de subrayado (ARGB). */
internal val HIGHLIGHT_COLORS = listOf(0xFFFFEB3B.toInt(), 0xFF81C784.toInt(), 0xFF64B5F6.toInt(), 0xFFF06292.toInt())

/** Marcadores y citas del volumen abierto. */
@Composable
internal fun NotesSheet(
    annotations: List<AnnotationEntity>,
    onDismiss: () -> Unit,
    onOpen: (AnnotationEntity) -> Unit,
    onEdit: (AnnotationEntity) -> Unit,
    onDelete: (AnnotationEntity) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        if (annotations.isEmpty()) {
            Text(
                "Sin marcadores ni citas. Marca la página con el icono del marcador, o selecciona texto y elige «Subrayar» o «Nota».",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp).navigationBarsPadding(),
            )
            return@ModalBottomSheet
        }
        LazyColumn(Modifier.navigationBarsPadding()) {
            items(annotations.sortedBy { it.toLocator()?.locations?.totalProgression ?: 0.0 }, key = { it.id }) { a ->
                val bookmark = a.kind == Quotes.BOOKMARK
                val progress = a.toLocator()?.locations?.totalProgression?.let { " · ${(it * 100).toInt()} %" }.orEmpty()
                ListItem(
                    leadingContent = {
                        if (bookmark) {
                            Icon(Icons.Default.Bookmark, null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(Color(a.color ?: HIGHLIGHT_COLORS[0])))
                        }
                    },
                    headlineContent = {
                        Text(a.text.ifBlank { "Marcador" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = {
                        Text((if (bookmark) "Marcador" else a.note?.takeIf { it.isNotBlank() } ?: "Cita") + progress, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        Row {
                            if (!bookmark) IconButton(onClick = { onEdit(a) }) { Icon(Icons.Default.FormatQuote, "Editar nota") }
                            IconButton(onClick = { onDelete(a) }) { Icon(Icons.Outlined.Delete, "Borrar") }
                        }
                    },
                    modifier = Modifier.clickable { onOpen(a) },
                )
            }
        }
    }
}

/** Nota y color de una cita. */
@Composable
internal fun AnnotationDialog(annotation: AnnotationEntity, onDismiss: () -> Unit, onSave: (AnnotationEntity) -> Unit, onDelete: () -> Unit) {
    var note by remember(annotation.id) { mutableStateOf(annotation.note.orEmpty()) }
    var color by remember(annotation.id) { mutableStateOf(annotation.color ?: HIGHLIGHT_COLORS[0]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cita") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("«${annotation.text}»", style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HIGHLIGHT_COLORS.forEach { c ->
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = c },
                        )
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Nota") }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(annotation.copy(note = note.trim().ifEmpty { null }, color = color)) }) { Text("Guardar") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Borrar", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}

/** Buscar en el libro: resultados con su contexto. */
@Composable
internal fun SearchSheet(search: SearchUi, onQuery: (String) -> Unit, onDismiss: () -> Unit, onOpen: (Locator) -> Unit) {
    var query by remember { mutableStateOf(search.query) }
    val keyboard = LocalSoftwareKeyboardController.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Buscar en el libro") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onQuery(query) }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            if (search.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            val info = when {
                search.error != null -> search.error
                search.query.isNotBlank() && !search.running -> if (search.results.isEmpty()) "Sin resultados" else "${search.results.size} resultados"
                else -> null
            }
            info?.let { Text(it, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(16.dp, 8.dp)) }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(search.results) { locator ->
                    ListItem(
                        overlineContent = { locator.title?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                        headlineContent = { Text(snippet(locator), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) },
                        modifier = Modifier.clickable { keyboard?.hide(); onOpen(locator) },
                    )
                }
            }
        }
    }
}

private fun snippet(locator: Locator): AnnotatedString = buildAnnotatedString {
    append(locator.text.before?.takeLast(60)?.trimStart().orEmpty())
    withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = Color(0x66FFEB3B))) { append(locator.text.highlight.orEmpty()) }
    append(locator.text.after?.take(80).orEmpty())
}

/** Contenido de una nota al pie en una ventana, sin salir de la página. */
@Composable
internal fun FootnoteDialog(html: String, onDismiss: () -> Unit) {
    val text = remember(html) { AnnotatedString.fromHtml(html) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nota") },
        text = { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
    )
}

/**
 * Brillo del lector. Por encima de [DIM_START] se usa el brillo de la ventana; por debajo se queda al
 * mínimo y se oscurece con una capa negra (más oscuro que el mínimo del sistema, para leer de noche).
 */
@Composable
internal fun ReaderBrightness(value: Float?) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity, value) {
        val attrs = activity.window.attributes
        attrs.screenBrightness = when {
            value == null -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            value >= DIM_START -> ((value - DIM_START) / (1f - DIM_START)).coerceIn(MIN_WINDOW, 1f)
            else -> MIN_WINDOW
        }
        activity.window.attributes = attrs
        onDispose {
            activity.window.attributes = activity.window.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    if (value != null && value < DIM_START) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (DIM_START - value) / DIM_START * MAX_DIM)))
    }
}

/** Franja del borde izquierdo: deslizar arriba/abajo cambia el brillo; un toque se pasa a [onTap]. */
@Composable
internal fun BrightnessEdge(value: Float?, modifier: Modifier, onChange: (Float) -> Unit, onTap: () -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var current by remember { mutableFloatStateOf(value ?: 0.6f) }
    val change by rememberUpdatedState(onChange)
    val tap by rememberUpdatedState(onTap)
    Box(
        modifier.width(28.dp).fillMaxHeight()
            .pointerInput(Unit) { detectTapGestures { tap() } }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true; current = value ?: 0.6f },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { _, dy ->
                    current = (current - dy / (size.height * 0.8f)).coerceIn(0f, 1f)
                    change(current)
                }
            },
    )
    if (dragging) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
                Text(
                    if (current < DIM_START) "Brillo ${(current * 100).toInt()} % (bajo el mínimo)" else "Brillo ${(current * 100).toInt()} %",
                    modifier = Modifier.padding(16.dp, 10.dp),
                )
            }
        }
    }
}

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val DIM_START = 0.2f
private const val MIN_WINDOW = 0.01f
private const val MAX_DIM = 0.75f
