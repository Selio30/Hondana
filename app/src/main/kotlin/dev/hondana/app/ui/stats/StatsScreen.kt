package dev.hondana.app.ui.stats

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.ReadingStats
import dev.hondana.app.data.StatsSummary
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.koin.compose.viewmodel.koinViewModel
import java.time.LocalDate
import java.time.format.TextStyle

data class StatsUi(val summary: StatsSummary, val titles: Map<Long, String>, val chaptersRead: Int, val librarySize: Int)

class StatsViewModel(db: HondanaDatabase) : ViewModel() {
    val state: StateFlow<StatsUi?> = combine(
        db.readingLogDao().observeAll(),
        db.seriesDao().observeLibrary(),
        db.chapterDao().observeReadCount(),
    ) { logs, library, read ->
        StatsUi(ReadingStats.summarize(logs, LocalDate.now()), library.associate { it.series.id to it.series.title }, read, library.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onBack: () -> Unit, vm: StatsViewModel = koinViewModel()) {
    val ui by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.estadisticas)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras)) } },
            )
        },
    ) { padding ->
        val state = ui ?: return@Scaffold
        val s = state.summary
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(stringResource(R.string.tiempo_leyendo), ReadingStats.duration(s.totalMs), Modifier.weight(1f))
                Tile(stringResource(R.string.racha_actual), days(s.currentStreak), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(stringResource(R.string.mejor_racha), days(s.longestStreak), Modifier.weight(1f))
                Tile(stringResource(R.string.media_por_dia_leido), ReadingStats.duration(s.averagePerDayMs), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(stringResource(R.string.capitulos_leidos), state.chaptersRead.toString(), Modifier.weight(1f))
                Tile(stringResource(R.string.paginas_pasadas), s.totalPages.toString(), Modifier.weight(1f))
            }

            Text(stringResource(R.string.ultimos_14_dias), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            DaysChart(s.recent)

            if (s.topSeries.isNotEmpty()) {
                Text(stringResource(R.string.lo_que_mas_has_leido), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                val max = s.topSeries.first().second.coerceAtLeast(1)
                s.topSeries.forEach { (id, ms) ->
                    Column {
                        Row {
                            Text(state.titles[id] ?: stringResource(R.string.serie_quitada), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(ReadingStats.duration(ms), style = MaterialTheme.typography.bodySmall)
                        }
                        LinearProgressIndicator(progress = { ms.toFloat() / max }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                    }
                }
            } else {
                Text(
                    stringResource(R.string.las_estadisticas_empiezan_a_contar_desde),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DaysChart(days: List<Pair<LocalDate, Long>>) {
    val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(60_000L)
    val bar = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val description = days.joinToString { (d, ms) -> "${d.dayOfMonth}: ${ReadingStats.duration(ms)}" }
    Column {
        Canvas(Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = description }) {
            val slot = size.width / days.size
            val w = slot * 0.6f
            days.forEachIndexed { i, (_, ms) ->
                val h = if (ms == 0L) 3f else (size.height * ms / max).coerceAtLeast(6f)
                drawRoundRect(
                    color = if (ms == 0L) empty else bar,
                    topLeft = Offset(i * slot + (slot - w) / 2, size.height - h),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
        }
        val locale = LocalConfiguration.current.locales[0]
        Row(Modifier.fillMaxWidth()) {
            days.forEach { (d, _) ->
                Text(
                    d.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

private fun days(n: Int) = if (n == 1) "1 día" else "$n días"
