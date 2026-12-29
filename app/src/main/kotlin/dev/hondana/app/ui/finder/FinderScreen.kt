package dev.hondana.app.ui.finder

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.R
import dev.hondana.app.data.FinderCandidate
import dev.hondana.app.data.FinderJob
import dev.hondana.app.data.FinderSearch
import dev.hondana.app.data.FinderWork
import org.koin.compose.viewmodel.koinViewModel
import dev.hondana.app.ui.FinderRoute
import androidx.compose.foundation.layout.aspectRatio
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.EmptyState
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE

/** Busca mangas y novelas en las fuentes del servidor y los añade a su biblioteca. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinderScreen(request: FinderRoute, onBack: () -> Unit, onOpenSettings: () -> Unit, vm: FinderViewModel = koinViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var title by rememberSaveable { mutableStateOf(request.title) }
    var novel by rememberSaveable { mutableStateOf(request.novel) }
    var onlySpain by rememberSaveable { mutableStateOf(false) }
    var pendingFirstSearch by rememberSaveable { mutableStateOf(request.search && !request.novel && request.title.isNotBlank()) }
    var chosenWork by remember { mutableStateOf<FinderWork?>(null) }
    var chosen by remember { mutableStateOf<FinderCandidate?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current

    // Al volver a la pantalla se recupera la búsqueda por donde vaya: sigue en el servidor.
    LifecycleStartEffect(vm) {
        vm.watch()
        onStopOrDispose { vm.stopWatching() }
    }
    LaunchedEffect(state.configured) {
        if (state.configured == true && pendingFirstSearch) {
            pendingFirstSearch = false
            vm.search(title.trim(), onlySpain)
        }
    }

    // Al volver con una búsqueda en marcha, el campo recuerda qué se buscaba.
    LaunchedEffect(state.search) {
        if (title.isBlank()) title = state.search.title.orEmpty()
    }

    val ready = title.isNotBlank() && !state.sending && (novel || !state.searching)
    fun submit() {
        if (!ready) return
        keyboard?.hide()
        if (novel) vm.addNovel(title.trim()) else vm.search(title.trim(), onlySpain)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.anadir_a_la_biblioteca)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) } },
            )
        },
    ) { padding ->
        if (state.configured == false) {
            EmptyState(Icons.Default.Search, stringResource(R.string.configura_el_buscador), Modifier.padding(padding)) {
                Button(onClick = onOpenSettings) { Text(stringResource(R.string.ajustes)) }
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false to R.string.manga, true to R.string.novela).forEachIndexed { i, (value, label) ->
                        SegmentedButton(novel == value, { novel = value }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(stringResource(label)) }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(MAX_TITLE) },
                    label = { Text(stringResource(if (novel) R.string.titulo_de_la_novela_o_enlace else R.string.titulo_en_romaji_ingles_o_espanol)) },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!novel) FilterChip(onlySpain, { onlySpain = !onlySpain }, { Text(stringResource(R.string.solo_espana)) })
                    Box(Modifier.weight(1f))
                    Button(onClick = ::submit, enabled = ready) { Text(stringResource(if (novel) R.string.anadir else R.string.buscar)) }
                }
            }
            state.error?.let { error ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = vm::watch) { Text(stringResource(R.string.reintentar)) }
                    }
                }
            }
            state.job?.let { job -> item { JobCard(job) } }
            if (!novel) {
                when (val search = state.search) {
                    FinderSearch.None -> if (state.job == null) item { Hint(stringResource(R.string.busca_en_las_fuentes_en_espanol)) }
                    is FinderSearch.Running -> item { SearchingCard(search) }
                    is FinderSearch.Works -> works(
                        search,
                        onChoose = { chosenWork = it },
                        onSearchSources = { vm.searchSources(search.title, onlySpain) },
                    )
                    is FinderSearch.Found -> results(
                        search,
                        onChoose = { chosen = it },
                        onLetServerChoose = { vm.addBest(search.title, onlySpain) },
                    )
                }
            }
        }
    }

    chosenWork?.let { work ->
        ConfirmDialog(
            work.title,
            stringResource(if (work.owned) R.string.ya_la_tienes_se_completa else R.string.el_servidor_buscara_sus_capitulos),
            completes = work.owned,
            onDismiss = { chosenWork = null },
            onConfirm = { vm.add(work, onlySpain) },
        )
    }
    chosen?.let { candidate ->
        ConfirmDialog(
            candidate.title,
            if (candidate.owned) stringResource(R.string.ya_la_tienes_se_anade_como_fuente, candidate.source)
            else stringResource(R.string.el_servidor_la_buscara_en_las_demas),
            onDismiss = { chosen = null },
            onConfirm = { vm.add(candidate, onlySpain) },
        )
    }
}

/** [completes]: ya está en la biblioteca, y se le buscan más fuentes. */
@Composable
private fun ConfirmDialog(title: String, text: String, completes: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(if (completes) R.string.completar_x_pregunta else R.string.anadir_x_pregunta, title)) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(stringResource(if (completes) R.string.completar else R.string.anadir)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) } },
)

/** Las obras que se llaman así. Buscar en las fuentes queda para lo que no esté en los catálogos. */
private fun LazyListScope.works(search: FinderSearch.Works, onChoose: (FinderWork) -> Unit, onSearchSources: () -> Unit) {
    if (search.works.isEmpty()) item { Hint(search.problem ?: stringResource(R.string.no_se_conoce_ninguna_obra)) }
    items(search.works, key = { it.id }) { WorkRow(it, onChoose = { onChoose(it) }) }
    item {
        TextButton(onClick = onSearchSources, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.no_esta_buscar_en_las_fuentes)) }
    }
}

private fun LazyListScope.results(search: FinderSearch.Found, onChoose: (FinderCandidate) -> Unit, onLetServerChoose: () -> Unit) {
    if (search.candidates.isEmpty()) {
        item { Hint(stringResource(R.string.no_se_ha_encontrado_nada_con_capitulos)) }
        return
    }
    // El servidor las manda ya agrupadas por obra, la más parecida primero.
    search.candidates.groupBy { it.title.trim().lowercase() }.values.forEach { work ->
        item { Text(work.first().title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium) }
        items(work, key = { it.id }) { CandidateRow(it, onChoose = { onChoose(it) }) }
    }
    item {
        TextButton(onClick = onLetServerChoose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.que_elija_el_servidor)) }
    }
}

@Composable
private fun WorkRow(work: FinderWork, onChoose: () -> Unit) = ResultRow(work.cover, work.title, onChoose, completes = work.owned) {
    val colors = MaterialTheme.colorScheme
    Text(work.title, style = MaterialTheme.typography.bodyLarge)
    val by = listOf(work.year?.toString().orEmpty(), work.author).filter(String::isNotEmpty).joinToString(" · ") // si no cabe, se corta el autor
    for (text in listOf(work.otherTitle, by).filter(String::isNotEmpty)) {
        Text(text, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Tags {
        if (work.owned) Tag(stringResource(R.string.ya_la_tienes), colors.secondaryContainer, colors.onSecondaryContainer)
        val chapters = work.chapters?.let { if (work.finished) pluralStringResource(R.plurals.capitulos, it, it) else stringResource(R.string.va_por_el_x, it) }
        for (text in listOfNotNull(work.type, work.status.replaceFirstChar(Char::uppercase), chapters, "+18".takeIf { work.adult })) {
            if (text.isNotEmpty()) Tag(text, colors.surfaceVariant, colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CandidateRow(candidate: FinderCandidate, onChoose: () -> Unit) = ResultRow(candidate.cover, candidate.title, onChoose) {
    val colors = MaterialTheme.colorScheme
    Text(candidate.source, style = MaterialTheme.typography.bodyLarge)
    Tags {
        if (candidate.fromSpain) Tag(stringResource(R.string.espana), colors.primaryContainer, colors.onPrimaryContainer)
        else Tag(stringResource(R.string.latinoamerica), colors.surfaceVariant, colors.onSurfaceVariant)
        Tag(pluralStringResource(R.plurals.capitulos, candidate.chapters, candidate.chapters), colors.surfaceVariant, colors.onSurfaceVariant)
        if (candidate.owned) Tag(stringResource(R.string.ya_la_tienes), colors.secondaryContainer, colors.onSecondaryContainer)
    }
}

@Composable
private fun ResultRow(cover: String?, title: String, onChoose: () -> Unit, completes: Boolean = false, about: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Cover(cover, title, Modifier.width(56.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { about() }
    FilledTonalButton(onClick = onChoose) { Text(stringResource(if (completes) R.string.completar else R.string.anadir)) }
}

@Composable
private fun Tags(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }

@Composable
private fun Tag(text: String, background: Color, content: Color) = Text(
    text,
    color = content,
    style = MaterialTheme.typography.labelSmall,
    modifier = Modifier.background(background, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
)

@Composable
private fun SearchingCard(search: FinderSearch.Running) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.buscando_x_y_segundos, search.title, search.seconds), style = MaterialTheme.typography.titleSmall)
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!search.works) Hint(stringResource(R.string.suele_tardar_entre_20_y_70_segundos))
        if (search.step.isNotBlank()) Hint(search.step)
    }
}

/** Cómo va lo que se está añadiendo, con lo último que cuenta el servidor. */
@Composable
private fun JobCard(job: FinderJob) {
    val colors = MaterialTheme.colorScheme
    val container = when (job.status) {
        FinderJob.Status.RUNNING -> colors.surfaceVariant
        FinderJob.Status.DONE -> colors.secondaryContainer
        FinderJob.Status.FAILED -> colors.errorContainer
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val status = when (job.status) {
                FinderJob.Status.RUNNING -> R.string.en_marcha
                FinderJob.Status.DONE -> R.string.terminado
                FinderJob.Status.FAILED -> R.string.terminado_con_error
            }
            Text(job.title, style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(stringResource(status), job.elapsed).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
            if (job.status == FinderJob.Status.RUNNING) LinearProgressIndicator(Modifier.fillMaxWidth())
            job.log.takeLast(LOG_LINES).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (job.waiting > 0) Text(stringResource(R.string.x_en_cola_detras, job.waiting), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

private const val MAX_TITLE = 200
private const val LOG_LINES = 3
