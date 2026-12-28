package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Hace [work] con cada una, de pocas en pocas. Cada servidor va por su cuenta: si uno no contesta, lo suyo se deja para la próxima vez, pero
 * no lo de los demás. Los fallos no se cuentan: lo que falle también se queda para la próxima.
 */
internal suspend fun <T> List<T>.forEachByServer(server: (T) -> String, work: suspend (T) -> Unit) = coroutineScope {
    for (items in groupBy(server).values) launch {
        for (group in items.chunked(PARALLEL)) {
            val errors = group.map { async { runCatchingCancellable { work(it) }.exceptionOrNull() } }.awaitAll()
            if (errors.all { it?.isServerDown() == true }) break
        }
    }
}

private const val PARALLEL = 4
