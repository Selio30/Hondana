package dev.hondana.app.ui.components

import android.view.RoundedCorner
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import kotlin.math.sqrt

/** Cuánto hay que apartar de los lados lo que esté a [distance] del final de la pantalla para que no lo corte la curva de sus esquinas. */
@Composable
internal fun bottomCornerInset(distance: Dp): Dp {
    val density = LocalDensity.current
    val radius = LocalView.current.rootWindowInsets?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0
    val bars = WindowInsets.navigationBars.getBottom(density)
    return with(density) { cornerInset(radius.toFloat(), bars + distance.toPx()).toDp() }
}

/** Lo que se mete hacia dentro una esquina de [radius] a [distance] del borde. */
internal fun cornerInset(radius: Float, distance: Float): Float {
    if (distance >= radius) return 0f
    val up = radius - distance.coerceAtLeast(0f)
    return radius - sqrt(radius * radius - up * up)
}
