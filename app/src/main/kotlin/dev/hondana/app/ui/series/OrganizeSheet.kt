package dev.hondana.app.ui.series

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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

/** Estado de lectura y categorías de una serie (y alta/baja de categorías). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OrganizeSheet(
    status: ReadingStatus?,
    categories: List<CategoryEntity>,
    selected: Set<Long>,
    onStatus: (ReadingStatus?) -> Unit,
    onToggle: (Long, Boolean) -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Estado de lectura", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(status == null, { onStatus(null) }, label = { Text("Sin estado") })
                ReadingStatus.entries.forEach { st -> FilterChip(status == st, { onStatus(st) }, label = { Text(st.label()) }) }
            }
            Text("Categorías", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            if (categories.isEmpty()) Text("Crea categorías para agrupar la biblioteca (p. ej. «Isekai», «Para releer»).", style = MaterialTheme.typography.bodySmall)
            categories.forEach { c ->
                val checked = c.id in selected
                Row(Modifier.fillMaxWidth().clickable { onToggle(c.id, !checked) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { onToggle(c.id, it) })
                    Text(c.name, Modifier.weight(1f))
                    var confirm by remember { mutableStateOf(false) }
                    if (confirm) {
                        Text("¿Borrar?", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.clickable { confirm = false; onDelete(c.id) }.padding(8.dp))
                    } else {
                        IconButton(onClick = { confirm = true }) { Icon(Icons.Outlined.Delete, "Borrar la categoría ${c.name}") }
                    }
                }
            }
            var name by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { name = it }, label = { Text("Nueva categoría") }, singleLine = true, modifier = Modifier.weight(1f))
                IconButton(onClick = { onCreate(name); name = "" }, enabled = name.isNotBlank()) { Icon(Icons.Default.Add, "Crear categoría") }
            }
        }
    }
}
