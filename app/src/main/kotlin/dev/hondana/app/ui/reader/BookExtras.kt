package dev.hondana.app.ui.reader

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.ListItemDefaults
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import dev.hondana.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.hondana.app.ui.components.focusOnShow
import dev.hondana.core.model.runCatchingCancellable
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.os.BatteryManager
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.unit.sp
import dev.hondana.app.data.Quotes
import dev.hondana.app.data.userMessage
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.core.database.AnnotationEntity
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.hondana.app.ui.components.bottomCornerInset

internal val HIGHLIGHT_COLORS = listOf(0xFFFFEB3B.toInt(), 0xFF81C784.toInt(), 0xFF64B5F6.toInt(), 0xFFF06292.toInt())

/** Pie de página persistente estilo ReadEra: barra con marcas de capítulo, página, tiempo, reloj y batería. */
@Composable
internal fun ReadingFooter(
    sectionTitle: String?,
    progression: Double,
    currentPage: Int?,
    totalPages: Int?,
    remainingMinutes: Int?,
    chapterMarks: List<Float>,
    background: Color,
    content: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var clockText by remember { mutableStateOf("") }
    var batteryPct by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            batteryPct = runCatchingCancellable {
                val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                if (level >= 0 && scale > 0) level * 100 / scale else null
            }.getOrNull()
            delay(30_000L)
        }
    }

    val fg = content.copy(alpha = 0.65f)
    Column(
        modifier
            .fillMaxWidth()
            .background(background)
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        // Línea fina de progreso con puntos de capítulo
        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
            val y = size.height / 2f
            drawLine(fg.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
            val fillX = size.width * progression.toFloat().coerceIn(0f, 1f)
            drawLine(fg.copy(alpha = 0.85f), Offset(0f, y), Offset(fillX, y), strokeWidth = 3f)
            for (m in chapterMarks) {
                val x = size.width * m.coerceIn(0f, 1f)
                drawCircle(fg.copy(alpha = 0.5f), radius = 2.5f, center = Offset(x, y))
            }
        }
        Spacer(Modifier.height(2.dp))
        // El texto va pegado al final de la pantalla, donde las esquinas ya se curvan.
        val corner = (bottomCornerInset(8.dp) - 10.dp).coerceAtLeast(0.dp)
        Row(Modifier.fillMaxWidth().padding(horizontal = corner), verticalAlignment = Alignment.CenterVertically) {
            Text(
                sectionTitle.orEmpty(),
                color = fg,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val info = listOfNotNull(
                if (currentPage != null && totalPages != null) "$currentPage/$totalPages" else null,
                "${(progression * 100).toInt()}%",
                remainingMinutes?.let { timeLeft(it) },
                clockText.takeIf { it.isNotEmpty() },
                batteryPct?.let { "$it%" },
            )
            Text(
                info.joinToString(" · "),
                color = fg,
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}

/** Visor de ilustraciones del EPUB a pantalla completa con pellizco/doble toque y guardar/compartir. */
@Composable
internal fun IllustrationsViewer(
    publication: Publication,
    illustrations: List<Link>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = initialIndex.coerceIn(0, (illustrations.size - 1).coerceAtLeast(0))) {
        illustrations.size.coerceAtLeast(1)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (illustrations.isEmpty()) {
            Text(stringResource(R.string.este_libro_no_contiene_ilustraciones), color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { idx ->
                val link = illustrations[idx]
                // null mientras se lee.
                val bitmap by produceState<Result<android.graphics.Bitmap>?>(null, link.href) {
                    value = withContext(Dispatchers.IO) {
                        runCatchingCancellable {
                            val bytes = publication.get(link)?.read()?.getOrNull() ?: error("Imagen vacía")
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Formato no válido")
                        }
                    }
                }
                ZoomablePage(modifier = Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val bmp = bitmap?.getOrNull()
                        if (bitmap?.isFailure == true) {
                            Text(stringResource(R.string.no_se_puede_ensenar_la_ilustracion), color = Color.White)
                        } else if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = link.title ?: stringResource(R.string.ilustracion, idx + 1),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                }
            }
        }
        // Barra superior del visor
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.cerrar), tint = Color.White) }
            Text(
                if (illustrations.isEmpty()) stringResource(R.string.ilustraciones) else "${pager.currentPage + 1} / ${illustrations.size}",
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            if (illustrations.isNotEmpty()) {
                IconButton(onClick = {
                    val link = illustrations[pager.currentPage]
                    scope.launch {
                        val msg = runCatchingCancellable {
                            val bytes = publication.get(link)?.read()?.getOrNull() ?: error("Imagen vacía")
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Formato no válido")
                            "Guardada en ${PageActions.save(context, bmp, PageActions.fileName(publication.metadata.title ?: "libro", "ilustración", pager.currentPage + 1))}"
                        }.getOrElse { it.userMessage("No se pudo guardar") }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                }) { Icon(Icons.Default.Download, stringResource(R.string.guardar), tint = Color.White) }
                IconButton(onClick = {
                    val link = illustrations[pager.currentPage]
                    scope.launch {
                        runCatchingCancellable {
                            val bytes = publication.get(link)?.read()?.getOrNull() ?: error("Imagen vacía")
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Formato no válido")
                            PageActions.share(context, PageActions.shareableUri(context, bmp))
                        }.onFailure { Toast.makeText(context, it.userMessage("No se pudo compartir"), Toast.LENGTH_SHORT).show() }
                    }
                }) { Icon(Icons.Default.Share, stringResource(R.string.compartir), tint = Color.White) }
            }
        }
    }
}

/** Marcadores y citas del volumen abierto. */
@Composable
internal fun NotesSheet(
    annotations: List<AnnotationEntity>,
    onDismiss: () -> Unit,
    onOpen: (AnnotationEntity) -> Unit,
    onEdit: (AnnotationEntity) -> Unit,
    onDelete: (AnnotationEntity) -> Unit,
) {
    HondanaSheet(onDismiss) {
        if (annotations.isEmpty()) {
            Text(
                stringResource(R.string.sin_marcadores_ni_citas_marca_la),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(24.dp).navigationBarsPadding(),
            )
            return@HondanaSheet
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
                        Text(a.text.ifBlank { stringResource(R.string.marcador) }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    },
                    supportingContent = {
                        Text((if (bookmark) stringResource(R.string.marcador) else a.note?.takeIf { it.isNotBlank() } ?: stringResource(R.string.cita)) + progress, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        Row {
                            if (!bookmark) IconButton(onClick = { onEdit(a) }) { Icon(Icons.Default.FormatQuote, stringResource(R.string.editar_nota)) }
                            IconButton(onClick = { onDelete(a) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.borrar)) }
                        }
                    },
                    modifier = Modifier.clickable { onOpen(a) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
        }
    }
}

@Composable
internal fun AnnotationDialog(
    annotation: AnnotationEntity,
    onDismiss: () -> Unit,
    onSave: (AnnotationEntity) -> Unit,
    onDelete: () -> Unit,
    /** Se ha abierto para escribir la nota. */
    writing: Boolean = false,
) {
    var note by rememberSaveable(annotation.id) { mutableStateOf(annotation.note.orEmpty()) }
    var color by rememberSaveable(annotation.id) { mutableIntStateOf(annotation.color ?: HIGHLIGHT_COLORS[0]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cita)) },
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
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.nota)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp).focusOnShow(writing))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(annotation.copy(note = note.trim().ifEmpty { null }, color = color)) }) { Text(stringResource(R.string.guardar)) } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.borrar), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) }
            }
        },
    )
}

@Composable
internal fun SearchSheet(search: SearchUi, onQuery: (String) -> Unit, onDismiss: () -> Unit, onOpen: (Locator) -> Unit) {
    var query by remember { mutableStateOf(search.query) }
    HondanaSheet(onDismiss) {
        val keyboard = LocalSoftwareKeyboardController.current // el de la hoja: el de fuera no manda sobre su teclado
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.buscar_en_el_libro)) },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onQuery(query) }), // taparía los resultados
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusOnShow(query.isBlank()),
            )
            if (search.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            val info = when {
                search.error != null -> search.error
                search.query.isNotBlank() && !search.running -> if (search.results.isEmpty()) stringResource(R.string.sin_resultados) else pluralStringResource(R.plurals.resultados, search.results.size, search.results.size)
                else -> null
            }
            info?.let { Text(it, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(16.dp, 8.dp)) }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(search.results) { locator ->
                    ListItem(
                        overlineContent = { locator.title?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                        headlineContent = { Text(snippet(locator), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) },
                        modifier = Modifier.clickable { keyboard?.hide(); onOpen(locator) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}

/** Lo encontrado con lo que lo rodea, sin cortar palabras por la mitad. */
internal fun snippet(locator: Locator): AnnotatedString = buildAnnotatedString {
    val before = locator.text.before.orEmpty()
    val after = locator.text.after.orEmpty()
    append(if (before.length <= SNIPPET_BEFORE) before.trimStart() else "…" + before.takeLast(SNIPPET_BEFORE).substringAfter(' ', ""))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = Color(0x66FFEB3B))) { append(locator.text.highlight.orEmpty()) }
    append(if (after.length <= SNIPPET_AFTER) after.trimEnd() else after.take(SNIPPET_AFTER).substringBeforeLast(' ', "") + "…")
}

private const val SNIPPET_BEFORE = 60
private const val SNIPPET_AFTER = 80

@Composable
internal fun FootnoteDialog(html: String, onDismiss: () -> Unit) {
    val text = remember(html) { AnnotatedString.fromHtml(html).let { it.subSequence(0, it.text.trimEnd().length) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nota)) },
        text = { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cerrar)) } },
    )
}

@Composable
internal fun ReaderBrightness(value: Float?) {
    WindowBrightness(value?.let { ((it - DIM_START) / (1f - DIM_START)).coerceIn(MIN_WINDOW, 1f) })
    if (value != null && value < DIM_START) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (DIM_START - value) / DIM_START * MAX_DIM)))
    }
}

@Composable
internal fun BrightnessEdge(value: Float?, modifier: Modifier, onChange: (Float) -> Unit, onTap: (Offset) -> Unit, onSwipe: (forward: Boolean) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var current by remember { mutableFloatStateOf(value ?: 0.6f) }
    // pointerInput(Unit) no se reinicia: sin esto cada arrastre partiría del brillo al abrir el libro.
    val latest by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val tap by rememberUpdatedState(onTap)
    val swipe by rememberUpdatedState(onSwipe)
    Box(
        modifier.width(28.dp).fillMaxHeight()
            .pointerInput(Unit) { detectTapGestures { tap(it) } }
            .pointerInput(Unit) {
                // De lado pasa página, como en el resto del texto.
                var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = { moved = 0f },
                    onDragEnd = { if (abs(moved) > SWIPE.toPx()) swipe(moved < 0) },
                ) { _, dx -> moved += dx }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true; current = latest ?: 0.6f },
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
                    if (current < DIM_START) stringResource(R.string.brillo_bajo_el_minimo, (current * 100).toInt()) else stringResource(R.string.brillo, (current * 100).toInt()),
                    modifier = Modifier.padding(16.dp, 10.dp),
                )
            }
        }
    }
}

/** Lo que hay que arrastrar de lado para pasar página. */
private val SWIPE = 32.dp

private const val DIM_START = 0.2f
private const val MIN_WINDOW = 0.01f
private const val MAX_DIM = 0.75f
