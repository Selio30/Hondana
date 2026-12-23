package dev.hondana.app.ui.series

import androidx.compose.material3.TriStateCheckbox
import androidx.compose.ui.state.ToggleableState
import dev.hondana.app.R
import dev.hondana.app.ui.components.HondanaSheet
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.hondana.app.ui.label
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.model.ReadingStatus
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.size

/** Estado de lectura y categorías de una serie, o de varias a la vez (y alta/baja de categorías). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrganizeSheet(
    status: ReadingStatus?,
    categories: List<CategoryEntity>,
    /** Categorías en las que están todas. */
    selected: Set<Long>,
    adult: Boolean,
    onAdult: (Boolean) -> Unit,
    onStatus: (ReadingStatus?) -> Unit,
    onToggle: (Long, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
    /** Son varias y cada una tiene un estado: no se marca ninguno. */
    mixedStatus: Boolean = false,
    /** Categorías en las que está alguna. */
    partial: Set<Long> = selected,
) {
    HondanaSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.estado_de_lectura), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(status == null && !mixedStatus, { onStatus(null) }, label = { Text(stringResource(R.string.sin_estado)) })
                ReadingStatus.entries.forEach { st -> FilterChip(status == st, { onStatus(st) }, label = { Text(st.label()) }) }
            }
            Text(stringResource(R.string.contenido), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            FilterChip(adult, { onAdult(!adult) }, label = { Text(stringResource(R.string.mas_18)) }, leadingIcon = if (adult) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null)
            Text(stringResource(R.string.categorias), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            if (categories.isEmpty()) Text(stringResource(R.string.crea_categorias_para_agrupar_la_biblioteca), style = MaterialTheme.typography.bodySmall)
            categories.forEach { c ->
                val checked = c.id in selected
                Row(Modifier.fillMaxWidth().clickable { onToggle(c.id, !checked) }, verticalAlignment = Alignment.CenterVertically) {
                    TriStateCheckbox(
                        state = if (checked) ToggleableState.On else if (c.id in partial) ToggleableState.Indeterminate else ToggleableState.Off,
                        onClick = { onToggle(c.id, !checked) },
                    )
                    Text(c.name, Modifier.weight(1f))
                    var confirm by remember { mutableStateOf(false) }
                    if (confirm) {
                        Text(stringResource(R.string.borrar_2), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { confirm = false; onDelete(c.id) }.padding(8.dp))
                    } else {
                        IconButton(onClick = { confirm = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.borrar_la_categoria, c.name)) }
                    }
                }
            }
            var name by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.nueva_categoria)) }, singleLine = true, modifier = Modifier.weight(1f))
                IconButton(onClick = { onCreate(name); name = "" }, enabled = name.isNotBlank()) { Icon(Icons.Default.Add, stringResource(R.string.crear_categoria)) }
            }
        }
    }
}
