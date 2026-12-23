package dev.hondana.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Lo que se puede hacer con lo seleccionado en una lista, abajo del todo y por encima de los botones de Android. */
@Composable
internal fun SelectionBar(actions: @Composable RowScope.() -> Unit) = Surface(Modifier.fillMaxWidth(), tonalElevation = 6.dp) {
    Row(Modifier.navigationBarsPadding().padding(4.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, content = actions)
}
