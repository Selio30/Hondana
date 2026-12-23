package dev.hondana.app.ui.feed

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.app.data.HiddenSeries
import dev.hondana.app.ui.components.DeleteQuoteDialog
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.model.runCatchingCancellable
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.Quotes
import dev.hondana.core.database.AnnotationWithContext
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.FormatQuote
import dev.hondana.app.ui.components.EmptyState
import dev.hondana.app.ui.components.groupedItemColors
import dev.hondana.app.ui.components.groupedRow
import androidx.compose.material.icons.filled.Search

class QuotesViewModel(private val db: HondanaDatabase, hidden: HiddenSeries) : ViewModel() {
    val all: StateFlow<List<AnnotationWithContext>?> =
        combine(db.annotationDao().observeAll(), hidden.ids) { quotes, hidden -> quotes.filterNot { it.seriesId in hidden } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(id: Long) = viewModelScope.launch { db.annotationDao().delete(id) }
}

/** Todas las citas y marcadores de todos los libros, con búsqueda y exportación a Markdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuotesScreen(onBack: () -> Unit, onOpen: (seriesId: Long, chapterId: Long, annotationId: Long) -> Unit, vm: QuotesViewModel = koinViewModel()) {
    val all by vm.all.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<AnnotationEntity?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shown = remember(all, query) {
        all.orEmpty().filter { q ->
            query.isBlank() || listOf(q.annotation.text, q.annotation.note.orEmpty(), q.seriesTitle).any { it.contains(query.trim(), ignoreCase = true) }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatchingCancellable {
                withContext(Dispatchers.IO) {
                    (context.contentResolver.openOutputStream(uri) ?: error("no se puede escribir")).use { it.write(Quotes.markdown(shown).toByteArray()) }
                }
            }.isSuccess
            Toast.makeText(context, if (ok) "Citas exportadas" else "No se pudo guardar", Toast.LENGTH_SHORT).show()
        }
    }
    deleting?.let { quote -> DeleteQuoteDialog(quote.note.orEmpty(), onDelete = { vm.delete(quote.id) }, onDismiss = { deleting = null }) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.citas_y_marcadores)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) } },
                actions = {
                    if (shown.isNotEmpty()) {
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Quotes.markdown(shown))
                            context.startActivity(Intent.createChooser(send, "Compartir citas"))
                        }) { Icon(Icons.Default.Share, stringResource(R.string.compartir_citas)) }
                        IconButton(onClick = { save.launch("citas-hondana.md") }) { Icon(Icons.Default.SaveAlt, stringResource(R.string.exportar_a_archivo_markdown)) }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val list = all ?: return@Column
            if (list.isEmpty()) {
                EmptyState(Icons.Default.FormatQuote, stringResource(R.string.aun_no_hay_citas_en_el))
                return@Column
            }
            OutlinedTextField(
                query, { query = it }, placeholder = { Text(stringResource(R.string.buscar_en_las_citas)) }, singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = CircleShape,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                itemsIndexed(shown, key = { _, item -> item.annotation.id }) { i, item ->
                    val a = item.annotation
                    ListItem(
                        colors = groupedItemColors(),
                        overlineContent = { Text("${item.seriesTitle} · ${item.chapterTitle}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        headlineContent = { Text(if (a.kind == Quotes.BOOKMARK) "Marcador${a.text.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()}" else "«${a.text}»", maxLines = 6, overflow = TextOverflow.Ellipsis) },
                        supportingContent = a.note?.takeIf { it.isNotBlank() }?.let { { Text(it, color = MaterialTheme.colorScheme.primary) } },
                        leadingContent = {
                            if (a.kind == Quotes.BOOKMARK) Icon(Icons.Default.Bookmark, null)
                            else Box(Modifier.size(14.dp).clip(CircleShape).background(Color(a.color ?: 0xFFFFEB3B.toInt())))
                        },
                        trailingContent = { IconButton(onClick = { if (a.note.isNullOrBlank()) vm.delete(a.id) else deleting = a }) { Icon(Icons.Outlined.Delete, stringResource(R.string.borrar)) } },
                        modifier = Modifier.animateItem().groupedRow(i, shown.size).clickable { onOpen(item.seriesId, a.chapterId, a.id) },
                    )
                }
            }
        }
    }
}
