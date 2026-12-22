package dev.hondana.app.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember

/** Lo que necesita una portada para viajar de la biblioteca a la ficha y volver. */
@OptIn(ExperimentalSharedTransitionApi::class)
internal class CoverTransition(val shared: SharedTransitionScope, val visibility: AnimatedVisibilityScope)

/** Null donde no hay viaje posible: fuera de la biblioteca y de la ficha. */
internal val LocalCoverTransition = compositionLocalOf<CoverTransition?> { null }

/** La portada de una serie, que es la misma en la biblioteca y en su ficha. No puede haber dos a la vista. */
@OptIn(ExperimentalSharedTransitionApi::class)
internal class SharedCover(private val seriesId: Long, private val transition: CoverTransition, private val state: SharedTransitionScope.SharedContentState) {
    /** Va de una pantalla a otra, o está a punto: en el primer fotograma todavía no se sabe si la otra pantalla la tiene. */
    val traveling: Boolean
        get() = transition.shared.isTransitionActive && state.isMatchFound ||
            TappedCover.of(seriesId) != null && transition.visibility.transition.run { currentState != targetState }

    @Composable
    fun place(modifier: Modifier): Modifier = with(transition.shared) { modifier.sharedElement(state, transition.visibility) }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun rememberSharedCover(seriesId: Long): SharedCover? {
    val transition = LocalCoverTransition.current ?: return null
    val state = with(transition.shared) { rememberSharedContentState("portada-$seriesId") }
    return remember(transition, state) { SharedCover(seriesId, transition, state) }
}

@Composable
internal fun Modifier.sharedCover(cover: SharedCover?): Modifier = cover?.place(this) ?: this

/** La portada que se acaba de tocar, para que la ficha la enseñe desde el primer fotograma, sin esperar a la base de datos. */
internal object TappedCover {
    private var last: Pair<Long, String?>? = null

    fun remember(seriesId: Long, url: String?) {
        last = seriesId to url
    }

    fun of(seriesId: Long): String? = last?.takeIf { it.first == seriesId }?.second
}
