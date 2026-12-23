package dev.hondana.app.ui.stats

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.HiddenSeries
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import dev.hondana.app.ui.components.Cover
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.SMALL_COVER_SHAPE
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.cover

data class StatsUi(val summary: StatsSummary, val series: Map<Long, SeriesEntity>, val chaptersRead: Int, val librarySize: Int)

class StatsViewModel(db: HondanaDatabase, hidden: HiddenSeries) : ViewModel() {
    val state: StateFlow<StatsUi?> = combine(
        db.readingLogDao().observeAll(),
        db.seriesDao().observeLibrary(),
        db.chapterDao().observeReadCount(),
        hidden.ids,
    ) { logs, library, read, hidden ->
        StatsUi(ReadingStats.summarize(logs, LocalDate.now(), hidden = hidden), library.associate { it.series.id to it.series }, read, library.size)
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
            Total(s)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(Icons.Default.EmojiEvents, stringResource(R.string.mejor_racha), days(s.longestStreak), Modifier.weight(1f))
                Tile(Icons.Default.Schedule, stringResource(R.string.media_por_dia_leido), ReadingStats.duration(s.averagePerDayMs), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(Icons.Default.DoneAll, stringResource(R.string.capitulos_leidos), state.chaptersRead.toString(), Modifier.weight(1f))
                Tile(Icons.AutoMirrored.Filled.MenuBook, stringResource(R.string.paginas_pasadas), s.totalPages.toString(), Modifier.weight(1f))
            }

            OptionGroup(stringResource(R.string.ultimos_14_dias), Modifier.padding(top = 8.dp)) { row { DaysChart(s.recent) } }

            if (s.topSeries.isNotEmpty()) {
                val max = s.topSeries.first().second.coerceAtLeast(1)
                OptionGroup(stringResource(R.string.lo_que_mas_has_leido), Modifier.padding(top = 8.dp)) {
                    s.topSeries.forEach { (id, ms) -> row { TopSeries(state.series[id], ms, ms.toFloat() / max) } }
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

/** El tiempo total y la racha, lo primero que se mira. */
@Composable
private fun Total(s: StatsSummary) = Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
    Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.tiempo_leyendo), style = MaterialTheme.typography.labelLarge)
            Text(ReadingStats.duration(s.totalMs), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.LocalFireDepartment, null, Modifier.size(32.dp))
            Text(days(s.currentStreak), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.racha_actual), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, label: String, value: String, modifier: Modifier) = Surface(modifier, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(value, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TopSeries(series: SeriesEntity?, ms: Long, fraction: Float) = Row(
    Modifier.padding(12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    val title = series?.title ?: stringResource(R.string.serie_quitada)
    Cover(series?.cover, title, Modifier.width(40.dp).aspectRatio(2f / 3f), SMALL_COVER_SHAPE, decorative = true)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ReadingStats.duration(ms), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = { })
    }
}

/** Minutos de cada día. Hoy destaca, y el día que más se leyó dice cuánto. */
@Composable
private fun DaysChart(days: List<Pair<LocalDate, Long>>) {
    val best = days.maxByOrNull { it.second }?.takeIf { it.second > 0 }
    val max = (best?.second ?: 0L).coerceAtLeast(60_000L)
    val scheme = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val description = days.joinToString { (d, ms) -> "${d.dayOfMonth}: ${ReadingStats.duration(ms)}" }
    Column(Modifier.padding(16.dp).semantics(mergeDescendants = true) { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (best != null) {
            Text(
                stringResource(R.string.el_dia_que_mas, "${best.first.dayOfWeek.getDisplayName(TextStyle.FULL, locale)} ${best.first.dayOfMonth}", ReadingStats.duration(best.second)),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
        }
        Row(Modifier.fillMaxWidth().height(132.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, (day, ms) ->
                val today = i == days.lastIndex
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height((104 * ms / max).toInt().coerceAtLeast(6).dp).clip(CircleShape)
                            .background(if (ms == 0L) scheme.surfaceContainerHighest else if (today) scheme.primary else scheme.primary.copy(alpha = 0.45f)),
                    )
                    Text(day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelSmall, color = if (today) scheme.primary else scheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun days(n: Int) = if (n == 1) "1 día" else "$n días"
