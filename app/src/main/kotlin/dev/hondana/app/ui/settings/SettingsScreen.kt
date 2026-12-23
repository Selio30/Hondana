package dev.hondana.app.ui.settings

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import androidx.compose.material.icons.filled.Info
import dev.hondana.app.BuildConfig
import dev.hondana.app.ui.components.ActionRow
import dev.hondana.app.ui.components.BadgeTone
import dev.hondana.app.ui.components.IconBadge
import dev.hondana.app.ui.components.OptionGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

internal enum class SettingsSection(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tone: BadgeTone,
    val keywords: String,
) {
    APPEARANCE("Apariencia", "Tema, negro puro, paleta y color de portada", Icons.Default.Palette, BadgeTone.PRIMARY, "tema oscuro claro amoled negro color paleta portada"),
    LIBRARY("Biblioteca", "Columnas, pestañas, gestos y capítulos nuevos", Icons.Default.CollectionsBookmark, BadgeTone.PRIMARY, "biblioteca columnas pestanas swipe gesto inicio novedades wifi suwayomi kavita duplicados"),
    READER("Lector", "Manga y novela ligera", Icons.AutoMirrored.Filled.MenuBook, BadgeTone.PRIMARY, "lector manga novela epub fuente e-ink diccionario orientacion brillo"),
    SERVERS("Servidores y seguimiento", "Kavita, Suwayomi, MyAnimeList y AniList", Icons.Default.Cloud, BadgeTone.SECONDARY, "kavita suwayomi servidor url api key mal myanimelist anilist login"),
    DOWNLOADS("Descargas", "Wi-Fi, automáticas, carpeta y espacio", Icons.Default.Download, BadgeTone.SECONDARY, "descargas wifi borrar espacio cache limite concurrencia"),
    DATA("Datos y copias", "Copias de seguridad e importar libros", Icons.Default.Storage, BadgeTone.SECONDARY, "copia backup restaurar carpeta local pdf cbz epub"),
    SECURITY("Seguridad", "Bloqueo con huella o PIN", Icons.Default.Security, BadgeTone.NEUTRAL, "seguridad bloqueo huella pin recientes capturas"),
    ABOUT("Acerca de Hondana", "Versión, actualizaciones e informe de fallos", Icons.Default.Info, BadgeTone.NEUTRAL, "version actualizar novedades github fallo error informe acerca"),
}

/** Cómo se juntan en la lista. */
private val SECTION_GROUPS = listOf(
    R.string.aspecto_y_lectura to listOf(SettingsSection.APPEARANCE, SettingsSection.LIBRARY, SettingsSection.READER),
    R.string.servidores_y_contenido to listOf(SettingsSection.SERVERS, SettingsSection.DOWNLOADS, SettingsSection.DATA),
    R.string.sistema to listOf(SettingsSection.SECURITY, SettingsSection.ABOUT),
)

/** Lo que hay puesto en cada sección, para no tener que entrar a mirarlo. */
@Composable
private fun SettingsSection.summary(state: SettingsState): String = when (this) {
    SettingsSection.SERVERS -> listOfNotNull(
        "Kavita".takeIf { state.form.kavitaUrl.isNotBlank() }, "Suwayomi".takeIf { state.form.suwayomiUrl.isNotBlank() },
        "MyAnimeList".takeIf { state.malLoggedIn }, "AniList".takeIf { state.aniListLoggedIn },
    ).joinToString(" · ").ifEmpty { stringResource(R.string.sin_configurar) }
    SettingsSection.DOWNLOADS -> listOfNotNull(
        state.downloadsBytes?.let { stringResource(R.string.x_usados, formatBytes(it)) },
        stringResource(if (state.downloads.onlyWifi) R.string.solo_con_wi_fi else R.string.con_cualquier_red),
    ).joinToString(" · ")
    SettingsSection.DATA -> stringResource(if (state.autoBackup.intervalHours > 0 && state.canBackUp) R.string.copias_automaticas_activadas else R.string.sin_copias_automaticas)
    SettingsSection.SECURITY -> stringResource(if (state.security.lock) R.string.bloqueo_activado else R.string.sin_bloqueo)
    SettingsSection.ABOUT -> stringResource(R.string.version_x, BuildConfig.VERSION_NAME)
    else -> subtitle
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLinkLibrary: () -> Unit,
    /** Sección por la que abrir (nombre de [SettingsSection]); vacío = la lista. */
    initialSection: String = "",
    vm: SettingsViewModel = koinViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf(SettingsSection.entries.firstOrNull { it.name == initialSection }) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    LifecycleResumeEffect(vm) {
        vm.refreshSessions()
        onPauseOrDispose { }
    }

    // El aviso de una sección («Copia guardada…») no debe seguir a la vista en las demás.
    val openSection: (SettingsSection?) -> Unit = { section = it; vm.clearStatus() }

    BackHandler(enabled = section != null || searching) {
        if (section != null) openSection(null)
        else { searching = false; query = "" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (section == null && searching) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.buscar_ajuste)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(section?.title ?: stringResource(R.string.ajustes))
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (section != null) openSection(null) else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.atras))
                    }
                },
                actions = {
                    if (section == null) {
                        IconButton(onClick = {
                            searching = !searching
                            if (!searching) query = ""
                        }) { Icon(Icons.Default.Search, stringResource(R.string.buscar)) }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.status?.let { msg ->
                Text(
                    msg,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).clickable { vm.clearStatus() },
                )
            }

            if (section == null) {
                val q = query.trim().lowercase()
                val shown = SettingsSection.entries.filter {
                    q.isEmpty() || it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q) || it.keywords.contains(q)
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    SECTION_GROUPS.forEach { (title, sections) ->
                        val visible = sections.filter { it in shown }
                        if (visible.isNotEmpty()) {
                            OptionGroup(stringResource(title)) {
                                visible.forEach { sec -> row { ActionRow(sec.title, sec.summary(state), icon = { IconBadge(sec.icon, sec.tone) }) { openSection(sec) } } }
                            }
                        }
                    }
                }
                if (shown.isEmpty()) {
                    Text(stringResource(R.string.no_hay_ajustes_que_coincidan_con, query), modifier = Modifier.padding(24.dp))
                }
            } else {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    when (section!!) {
                        SettingsSection.APPEARANCE -> AppearanceSection(state, vm)
                        SettingsSection.LIBRARY -> LibrarySection(state, vm)
                        SettingsSection.READER -> ReaderSection(state, vm)
                        SettingsSection.SERVERS -> ServersSection(state, vm, onLinkLibrary)
                        SettingsSection.DOWNLOADS -> DownloadsSection(state, vm)
                        SettingsSection.DATA -> DataSection(state, vm)
                        SettingsSection.ABOUT -> AboutSection()
                        SettingsSection.SECURITY -> SecuritySection(state, vm)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    placeholder: String? = null,
    secret: Boolean = false,
    autofill: ContentType? = null,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth().then(
            if (autofill != null) Modifier.semantics { contentType = autofill } else Modifier,
        ),
    )
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}
