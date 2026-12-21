package dev.hondana.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Pestaña "Más": citas, estadísticas y ajustes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(onQuotes: () -> Unit, onStats: () -> Unit, onSettings: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("Más") }) }) { padding ->
        Column(Modifier.padding(padding)) {
            ListItem(
                headlineContent = { Text("Citas y marcadores") },
                supportingContent = { Text("Lo subrayado en todas las novelas; se puede exportar") },
                leadingContent = { Icon(Icons.Default.FormatQuote, null) },
                modifier = Modifier.clickable(onClick = onQuotes),
            )
            ListItem(
                headlineContent = { Text("Estadísticas") },
                supportingContent = { Text("Tiempo de lectura, rachas y series más leídas") },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.ShowChart, null) },
                modifier = Modifier.clickable(onClick = onStats),
            )
            ListItem(
                headlineContent = { Text("Ajustes") },
                supportingContent = { Text("Servidores, MyAnimeList, descargas, copia de seguridad, carpeta y bloqueo") },
                leadingContent = { Icon(Icons.Default.Settings, null) },
                modifier = Modifier.clickable(onClick = onSettings),
            )
        }
    }
}
