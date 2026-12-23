package dev.hondana.app.data

import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Series que no se enseñan fuera de la biblioteca —Novedades, Historial, Estadísticas, Citas, avisos y widgets—: las que son
 * solo para adultos si está puesto «Ocultar +18». Las completadas solo se ocultan en la biblioteca, que es donde estorban.
 */
class HiddenSeries(db: HondanaDatabase, settings: SettingsRepository) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val ids: Flow<Set<Long>> = settings.library.map { it.hideAdult }.distinctUntilChanged()
        .flatMapLatest { hide ->
            if (!hide) flowOf(emptySet())
            else db.seriesDao().observeAll().map { all -> all.filter { it.isAdult }.mapTo(HashSet()) { it.id } }
        }
        .distinctUntilChanged()
}
