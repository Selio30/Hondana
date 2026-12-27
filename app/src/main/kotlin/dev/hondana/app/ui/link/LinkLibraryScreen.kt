package dev.hondana.app.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.R
import dev.hondana.app.data.LinkProposal
import dev.hondana.app.data.LinkProposal.Match
import dev.hondana.core.database.cover
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.DoneAll
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.EmptyState
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import dev.hondana.app.ui.components.groupedItemColors
import dev.hondana.app.ui.components.groupedRow

/** Vincula la biblioteca entera con los servicios que tengan sesión: busca, enseña lo encontrado y vincula lo que se marque. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkLibraryScreen(onBack: () -> Unit, vm: LinkLibraryViewModel = koinViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.vincular_la_biblioteca)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) } },
            )
        },
        bottomBar = {
            val review = state.step as? LinkStep.Review
            if (review != null && review.selected.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Button(onClick = vm::link, modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                        Text(pluralStringResource(R.plurals.vincular_series, review.selected.size, review.selected.size))
                    }
                }
            }
        },
    ) { padding ->
        when (val step = state.step) {
            LinkStep.Start -> Message(padding) {
                Text(stringResource(R.string.vincular_la_biblioteca_explicacion))
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(onClick = vm::search) { Text(stringResource(R.string.buscar_coincidencias)) }
            }
            is LinkStep.Working -> Message(padding) {
                Text(stringResource(if (step.linking) R.string.vinculando else R.string.buscando_coincidencias))
                // Al terminar de leer las series queda preguntar por ellas, que no se puede medir.
                if (step.done == step.total) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    LinearProgressIndicator(progress = { step.done.toFloat() / step.total }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.x_de_y, step.done, step.total), style = MaterialTheme.typography.labelMedium)
                }
            }
            is LinkStep.Review -> Review(step, state.error, vm::toggle, vm::toggleAll, padding)
            is LinkStep.Done -> Message(padding) {
                Text(pluralStringResource(R.plurals.series_vinculadas, step.report.linked, step.report.linked), style = MaterialTheme.typography.titleMedium)
                if (step.report.failed.isNotEmpty()) {
                    Text(stringResource(R.string.no_se_pudieron_vincular, step.report.failed.joinToString(", ")), color = MaterialTheme.colorScheme.error)
                    step.report.reason?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Button(onClick = onBack) { Text(stringResource(R.string.listo)) }
            }
        }
    }
}

@Composable
private fun Message(padding: PaddingValues, content: @Composable () -> Unit) = Column(
    Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) { content() }

@Composable
private fun Review(
    review: LinkStep.Review,
    error: String?,
    onToggle: (Long) -> Unit,
    onToggleAll: (Set<Long>) -> Unit,
    padding: PaddingValues,
) {
    if (review.proposals.isEmpty()) {
        EmptyState(Icons.Default.DoneAll, stringResource(R.string.ya_esta_todo_vinculado), Modifier.padding(padding))
        return
    }
    val byMatch = review.proposals.groupBy { it.match }
    LazyColumn(Modifier.padding(padding).fillMaxSize()) {
        error?.let { item { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
        section(R.string.enlace_exacto, R.string.enlace_exacto_explicacion, byMatch[Match.EXACT], review.selected, onToggle, onToggleAll)
        section(R.string.mismo_titulo, R.string.mismo_titulo_explicacion, byMatch[Match.SAME_TITLE], review.selected, onToggle, onToggleAll)
        section(R.string.parecidas, R.string.parecidas_explicacion, byMatch[Match.SIMILAR], review.selected, onToggle, onToggleAll)
        section(R.string.sin_coincidencias, R.string.sin_coincidencias_explicacion, byMatch[Match.NONE], review.selected, onToggle, onToggleAll)
    }
}

private fun LazyListScope.section(
    title: Int,
    explanation: Int,
    proposals: List<LinkProposal>?,
    selected: Set<Long>,
    onToggle: (Long) -> Unit,
    onToggleAll: (Set<Long>) -> Unit,
) {
    if (proposals.isNullOrEmpty()) return
    item {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.titulo_y_cuantas, stringResource(title), proposals.size), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(explanation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val ids = proposals.filter { it.ids.isNotEmpty() }.mapTo(HashSet()) { it.series.id }
            if (ids.size > 1) {
                TextButton(onClick = { onToggleAll(ids) }) {
                    Text(stringResource(if (selected.containsAll(ids)) R.string.quitar_todas else R.string.marcar_todas))
                }
            }
        }
    }
    itemsIndexed(proposals, key = { _, it -> it.series.id }) { i, it -> ProposalRow(it, it.series.id in selected, Modifier.groupedRow(i, proposals.size)) { onToggle(it.series.id) } }
}

/** La serie de la biblioteca junto a la obra encontrada, para comparar título y portada de un vistazo. */
@Composable
private fun ProposalRow(proposal: LinkProposal, checked: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val series = proposal.series
    if (proposal.ids.isEmpty()) {
        ListItem(colors = groupedItemColors(), modifier = modifier, leadingContent = { SmallCover(series.cover) }, headlineContent = { Text(series.title) })
        return
    }
    ListItem(
        colors = groupedItemColors(),
        leadingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallCover(series.cover)
                proposal.found?.let { SmallCover(it.coverUrl) }
            }
        },
        headlineContent = { Text(series.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = proposal.found?.let { found ->
            {
                val kind = stringResource(if (found.isNovel) R.string.novela else R.string.manga)
                Text(listOfNotNull(found.title, kind, found.year?.toString()).joinToString(" · "))
            }
        },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        modifier = modifier.toggleable(value = checked, role = Role.Checkbox) { onToggle() },
    )
}

@Composable
private fun SmallCover(url: String?) = Cover(url, "", Modifier.width(44.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true)
