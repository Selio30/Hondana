package dev.hondana.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults

/** Color de la ficha que rodea al icono de una fila. */
internal enum class BadgeTone { PRIMARY, SECONDARY, TERTIARY, ERROR, NEUTRAL }

/** Icono dentro de una ficha redonda de color. */
@Composable
internal fun IconBadge(icon: ImageVector, tone: BadgeTone = BadgeTone.NEUTRAL, size: Dp = 40.dp) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        BadgeTone.PRIMARY -> scheme.primaryContainer to scheme.onPrimaryContainer
        BadgeTone.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
        BadgeTone.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        BadgeTone.ERROR -> scheme.errorContainer to scheme.onErrorContainer
        BadgeTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Box(Modifier.size(size).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = content)
    }
}

/** Filas de un [OptionGroup]. */
internal class OptionScope {
    val rows = mutableListOf<@Composable () -> Unit>()
    fun row(content: @Composable () -> Unit) {
        rows += content
    }
}

/**
 * Opciones relacionadas, como en los ajustes de Android: cada una en su ficha, juntas y con las esquinas de fuera
 * redondeadas.
 *
 * Es `inline` para que las filas que dependen de otra salgan y se vayan al momento: si no, Compose repite solo [content] y
 * el grupo no se entera de que ahora hay más o menos filas.
 */
@Composable
internal inline fun OptionGroup(title: String? = null, modifier: Modifier = Modifier, content: @Composable OptionScope.() -> Unit) {
    val scope = OptionScope()
    scope.content()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (title != null) {
            Text(title, Modifier.padding(start = 16.dp, top = 4.dp, bottom = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        scope.rows.forEachIndexed { i, row ->
            Surface(shape = groupShape(i, scope.rows.size), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) { row() }
        }
    }
}

/** Aspecto de grupo para la fila [index] de una lista de [count], como en Ajustes, donde la lista es larga y no cabe en un [OptionGroup]. */
@Composable
internal fun Modifier.groupedRow(index: Int, count: Int): Modifier =
    padding(horizontal = 16.dp, vertical = 1.dp).fillMaxWidth().clip(groupShape(index, count)).background(MaterialTheme.colorScheme.surfaceContainer)

/** Para poner un `ListItem` sobre el fondo de [groupedRow]. */
@Composable
internal fun groupedItemColors(): ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

/** Esquinas de la fila [index] de un grupo de [count]: redondas por fuera y casi rectas entre filas. */
internal fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) OUTER else INNER
    val bottom = if (index == count - 1) OUTER else INNER
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** Fila con icono, título, detalle y algo a la derecha. */
@Composable
internal fun OptionRow(
    title: String,
    subtitle: String? = null,
    icon: @Composable (() -> Unit)? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        icon?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = subtitleColor)
        }
        trailing?.invoke()
    }
}

/** Lleva a otra pantalla o hace algo al tocarla. */
@Composable
internal fun ActionRow(title: String, subtitle: String? = null, icon: @Composable (() -> Unit)? = null, enabled: Boolean = true, arrow: Boolean = true, onClick: () -> Unit) = OptionRow(
    title = title,
    subtitle = subtitle,
    icon = icon,
    modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    trailing = if (arrow) ({ Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }) else null,
)

@Composable
internal fun SwitchRow(title: String, subtitle: String? = null, icon: ImageVector, checked: Boolean, tone: BadgeTone? = null, onChange: (Boolean) -> Unit) = OptionRow(
    title = title,
    subtitle = subtitle,
    // Con ficha si va entre filas que la llevan, para que queden alineadas.
    icon = { if (tone != null) IconBadge(icon, tone) else RowIcon(icon) },
    modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    trailing = { Switch(checked = checked, onCheckedChange = null) },
)

/** Una opción de varias: enseña la elegida y, al tocarla, todas. */
@Composable
internal fun <T> ChoiceRow(title: String, icon: ImageVector, options: List<Pair<T, String>>, selected: T, detail: String? = null, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OptionRow(
        title = title,
        subtitle = options.firstOrNull { it.first == selected }?.second,
        subtitleColor = MaterialTheme.colorScheme.primary,
        icon = { RowIcon(icon) },
        modifier = Modifier.clickable { open = true },
    )
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                detail?.let { Text(it, Modifier.padding(bottom = 8.dp)) }
                options.forEach { (value, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .selectable(selected = value == selected, role = Role.RadioButton) { open = false; onSelect(value) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancelar)) } },
    )
}

@Composable
internal fun SliderRow(title: String, value: String, icon: ImageVector, position: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RowIcon(icon)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Slider(position, onChange, valueRange = range, steps = steps)
        }
    }
}

/** Icono de las filas que no llevan a otra pantalla: sin ficha, para que no pesen tanto. */
@Composable
internal fun RowIcon(icon: ImageVector) = Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

private val OUTER = 20.dp
private val INNER = 4.dp
