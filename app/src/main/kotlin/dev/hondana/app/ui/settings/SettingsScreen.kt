package dev.hondana.app.ui.settings

import dev.hondana.app.R
import androidx.compose.ui.res.stringResource
import dev.hondana.app.data.SuwayomiVisibility
import dev.hondana.core.model.runCatchingCancellable
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.data.AppLock
import dev.hondana.app.data.AppPalette
import dev.hondana.app.data.Backup
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.data.ThemeMode
import dev.hondana.app.ui.authenticate
import dev.hondana.app.ui.canLock
import org.koin.androidx.compose.koinViewModel
import java.text.DateFormat
import java.util.Date
import androidx.compose.material.icons.filled.Info

internal enum class SettingsSection(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: String,
) {
    APPEARANCE("Apariencia", "Tema, AMOLED puro, paleta y color de portada", Icons.Default.Palette, "tema oscuro claro amoled negro color paleta portada"),
    LIBRARY("Biblioteca", "Columnas, pestañas, gestos swipe, inicio y novedades", Icons.Default.CollectionsBookmark, "biblioteca columnas pestanas swipe gesto inicio novedades wifi suwayomi kavita duplicados"),
    READER("Lector", "Preferencias globales de manga y novela ligera", Icons.AutoMirrored.Filled.MenuBook, "lector manga novela epub fuente e-ink diccionario orientacion brillo"),
    SERVERS("Servidores y seguimiento", "Kavita, Suwayomi, MyAnimeList y AniList", Icons.Default.Cloud, "kavita suwayomi servidor url api key mal myanimelist anilist login"),
    DOWNLOADS("Descargas", "Wi-Fi, auto-descarga, adelantar, retención y espacio", Icons.Default.Download, "descargas wifi borrar espacio cache limite concurrencia"),
    DATA("Datos y copias", "Carpeta vigilada y copias automáticas", Icons.Default.Storage, "copia backup restaurar carpeta local pdf cbz epub"),
    SECURITY("Seguridad", "Bloqueo con huella/PIN y pantalla segura", Icons.Default.Security, "seguridad bloqueo huella pin recientes capturas"),
    ABOUT("Acerca de Hondana", "Versión, actualizaciones e informe de fallos", Icons.Default.Info, "version actualizar novedades github fallo error informe acerca"),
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
                shown.forEach { sec ->
                    ListItem(
                        headlineContent = { Text(sec.title) },
                        supportingContent = { Text(sec.subtitle) },
                        leadingContent = { Icon(sec.icon, null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable { openSection(sec) },
                    )
                }
                if (shown.isEmpty()) {
                    Text(stringResource(R.string.no_hay_ajustes_que_coincidan_con, query), modifier = Modifier.padding(24.dp))
                }
            } else {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSection(state: SettingsState, vm: SettingsViewModel) {
    val app = state.app
    SectionLabel(stringResource(R.string.modo_de_tema))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(ThemeMode.SYSTEM to stringResource(R.string.sistema), ThemeMode.LIGHT to stringResource(R.string.claro), ThemeMode.DARK to stringResource(R.string.oscuro)).forEach { (m, label) ->
            FilterChip(app.themeMode == m, { vm.setApp { it.copy(themeMode = m) } }, label = { Text(label) })
        }
    }
    SwitchOption(stringResource(R.string.negro_puro_amoled), stringResource(R.string.fondo_negro_absoluto_en_modo_oscuro), app.amoled) { v ->
        vm.setApp { it.copy(amoled = v) }
    }
    SectionLabel(stringResource(R.string.paleta_de_colores))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            AppPalette.DYNAMIC to stringResource(R.string.dinamico),
            AppPalette.INDIGO to stringResource(R.string.indigo),
            AppPalette.TACHIYOMI to stringResource(R.string.mihon_azul),
            AppPalette.MIDNIGHT_DUSK to stringResource(R.string.midnight_dusk),
            AppPalette.STRAWBERRY to stringResource(R.string.fresa),
            AppPalette.GREEN_APPLE to stringResource(R.string.manzana_verde),
        ).forEach { (p, label) ->
            FilterChip(app.palette == p, { vm.setApp { it.copy(palette = p) } }, label = { Text(label) })
        }
    }
    SwitchOption(
        stringResource(R.string.color_de_acento_desde_la_portada),
        stringResource(R.string.adapta_la_ficha_de_serie_al),
        app.dynamicCoverColor,
    ) { v -> vm.setApp { it.copy(dynamicCoverColor = v) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibrarySection(state: SettingsState, vm: SettingsViewModel) {
    val context = LocalContext.current
    val lib = state.library
    val app = state.app
    SectionLabel(stringResource(R.string.inicio_y_visualizacion))
    SwitchOption(
        stringResource(R.string.abrir_el_ultimo_libro_al_iniciar),
        stringResource(R.string.continua_directamente_la_ultima_serie_leida),
        app.openLastOnStart,
    ) { v -> vm.setApp { it.copy(openLastOnStart = v) } }
    SwitchOption(stringResource(R.string.pestanas_deslizables_de_categorias), null, lib.categoryTabs) { v -> vm.setLibrary { it.copy(categoryTabs = v) } }
    if (lib.categoryTabs) {
        SwitchOption(stringResource(R.string.mostrar_numero_de_series_en_pestanas), null, lib.showTabCount) { v -> vm.setLibrary { it.copy(showTabCount = v) } }
    }
    Text(stringResource(R.string.series_de_suwayomi), style = MaterialTheme.typography.bodyMedium)
    Text(
        stringResource(R.string.si_suwayomi_descarga_a_la_carpeta),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            SuwayomiVisibility.HIDDEN to stringResource(R.string.ocultar),
            SuwayomiVisibility.MISSING_IN_KAVITA to stringResource(R.string.solo_las_que_no_estan_en),
            SuwayomiVisibility.ALL to stringResource(R.string.mostrar_todas),
        ).forEach { (mode, label) ->
            FilterChip(lib.suwayomi == mode, { vm.setLibrary { it.copy(suwayomi = mode) } }, label = { Text(label) })
        }
    }
    Text("Columnas en vertical: ${if (lib.columnsPortrait == 0) "Auto" else lib.columnsPortrait}")
    Slider(lib.columnsPortrait.toFloat(), { v -> vm.setLibrary { it.copy(columnsPortrait = v.toInt()) } }, valueRange = 0f..6f, steps = 5)
    Text("Columnas en horizontal: ${if (lib.columnsLandscape == 0) "Auto" else lib.columnsLandscape}")
    Slider(lib.columnsLandscape.toFloat(), { v -> vm.setLibrary { it.copy(columnsLandscape = v.toInt()) } }, valueRange = 0f..8f, steps = 7)

    HorizontalDivider()
    SectionLabel(stringResource(R.string.gestos_al_deslizar_un_capitulo))
    Text(stringResource(R.string.deslizar_a_la_derecha), style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SwipeAction.entries.forEach { a ->
            FilterChip(app.chapterSwipeStart == a, { vm.setApp { it.copy(chapterSwipeStart = a) } }, label = { Text(a.label()) })
        }
    }
    Text(stringResource(R.string.deslizar_a_la_izquierda), style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SwipeAction.entries.forEach { a ->
            FilterChip(app.chapterSwipeEnd == a, { vm.setApp { it.copy(chapterSwipeEnd = a) } }, label = { Text(a.label()) })
        }
    }

    HorizontalDivider()
    SectionLabel(stringResource(R.string.comprobacion_de_capitulos_nuevos))
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to stringResource(R.string.nunca), 6 to stringResource(R.string.t_6_h), 12 to stringResource(R.string.t_12_h), 24 to stringResource(R.string.diario), 48 to stringResource(R.string.t_48_h), 168 to stringResource(R.string.semanal)).forEach { (hours, label) ->
            FilterChip(state.updates.intervalHours == hours, {
                vm.setUpdates { it.copy(intervalHours = hours) }
                if (hours > 0 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }, label = { Text(label) })
        }
    }
    if (state.updates.intervalHours > 0) {
        SwitchOption(stringResource(R.string.solo_con_wi_fi), null, state.updates.onlyWifi) { v -> vm.setUpdates { it.copy(onlyWifi = v) } }
        SwitchOption(stringResource(R.string.solo_mientras_carga), null, state.updates.onlyCharging) { v -> vm.setUpdates { it.copy(onlyCharging = v) } }
        SwitchOption(stringResource(R.string.solo_series_ya_empezadas), null, state.updates.onlyStarted) { v -> vm.setUpdates { it.copy(onlyStarted = v) } }
        SwitchOption(
            stringResource(R.string.saltar_series_terminadas),
            stringResource(R.string.finalizadas_en_el_servidor_o_marcadas),
            state.updates.skipCompleted,
        ) { v -> vm.setUpdates { it.copy(skipCompleted = v) } }
        if (state.categories.isNotEmpty()) {
            Text(stringResource(R.string.categorias_a_comprobar_ninguna_todas), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.categories.forEach { cat ->
                    val included = cat.id in state.updates.includedCategoryIds
                    FilterChip(
                        selected = included,
                        onClick = {
                            vm.setUpdates {
                                val next = if (included) it.includedCategoryIds - cat.id else it.includedCategoryIds + cat.id
                                it.copy(includedCategoryIds = next)
                            }
                        },
                        label = { Text(cat.name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderSection(state: SettingsState, vm: SettingsViewModel) {
    SectionLabel(stringResource(R.string.manga_comic))
    SwitchOption(stringResource(R.string.recortar_bordes_blancos_o_negros), null, state.manga.cropBorders) { v -> vm.setManga { it.copy(cropBorders = v) } }
    SwitchOption(stringResource(R.string.modo_e_ink), stringResource(R.string.sin_animaciones_y_con_fondo_blanco), state.manga.eink) { v -> vm.setManga { it.copy(eink = v) } }
    HorizontalDivider()
    SectionLabel(stringResource(R.string.novela_ligera_epub))
    SwitchOption(stringResource(R.string.respetar_colores_del_libro), stringResource(R.string.conserva_colores_de_dialogos_o_nombres), state.book.keepBookColors) { v ->
        vm.setBook { it.copy(keepBookColors = v) }
    }
    SwitchOption(stringResource(R.string.brillo_por_arrastre_en_el_borde), null, state.book.brightnessEdge) { v ->
        vm.setBook { it.copy(brightnessEdge = v) }
    }
    Text(
        stringResource(R.string.el_resto_de_opciones_orientacion_fondo),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ServersSection(state: SettingsState, vm: SettingsViewModel, onLinkLibrary: () -> Unit) {
    val context = LocalContext.current
    val f = state.form
    SectionLabel(stringResource(R.string.kavita))
    Field(stringResource(R.string.url), f.kavitaUrl, stringResource(R.string.ejemplo_url_kavita)) { v -> vm.edit { it.copy(kavitaUrl = v) } }
    Field(stringResource(R.string.api_key), f.kavitaApiKey, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(kavitaApiKey = v) } }

    SectionLabel(stringResource(R.string.suwayomi_server))
    Field(stringResource(R.string.url), f.suwayomiUrl, stringResource(R.string.ejemplo_url_suwayomi)) { v -> vm.edit { it.copy(suwayomiUrl = v) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("LOGIN" to stringResource(R.string.login_simple_ui), "BASIC_AUTH" to stringResource(R.string.basic_auth)).forEach { (mode, label) ->
            FilterChip(f.suwayomiAuth == mode, { vm.edit { it.copy(suwayomiAuth = mode) } }, label = { Text(label) })
        }
    }
    Field(stringResource(R.string.usuario_vacio_si_no_hay_autenticacion), f.suwayomiUser, autofill = ContentType.Username) { v -> vm.edit { it.copy(suwayomiUser = v) } }
    Field(stringResource(R.string.contrasena), f.suwayomiPassword, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(suwayomiPassword = v) } }

    SectionLabel(stringResource(R.string.buscador_manga_add))
    Field(stringResource(R.string.url), f.finderUrl) { v -> vm.edit { it.copy(finderUrl = v) } }
    Field(stringResource(R.string.usuario), f.finderUser, autofill = ContentType.Username) { v -> vm.edit { it.copy(finderUser = v) } }
    Field(stringResource(R.string.contrasena), f.finderPassword, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(finderPassword = v) } }

    val autofill = LocalAutofillManager.current
    Button(
        onClick = { autofill?.commit(); vm.saveAndTest() },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.guardar_y_probar_conexion)) }

    HorizontalDivider()
    SectionLabel(stringResource(R.string.myanimelist))
    when {
        !state.malConfigured -> Text(stringResource(R.string.anade_mal_clientid_a_local_properties))
        state.malLoggedIn -> OutlinedButton(onClick = { vm.malLogout() }) { Text(stringResource(R.string.cerrar_sesion_de_mal)) }
        else -> Button(onClick = {
            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(vm.malAuthUrl()))
        }) { Text(stringResource(R.string.conectar_con_myanimelist)) }
    }

    HorizontalDivider()
    SectionLabel(stringResource(R.string.anilist))
    when {
        !state.aniListConfigured -> Text(stringResource(R.string.anade_anilist_clientid_a_local_properties))
        state.aniListLoggedIn -> OutlinedButton(onClick = { vm.aniListLogout() }) { Text(stringResource(R.string.cerrar_sesion_de_anilist)) }
        else -> Button(onClick = {
            CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(vm.aniListAuthUrl()))
        }) { Text(stringResource(R.string.conectar_con_anilist)) }
    }
    if (state.malLoggedIn || state.aniListLoggedIn) {
        HorizontalDivider()
        SectionLabel(stringResource(R.string.vincular_la_biblioteca))
        Text(stringResource(R.string.vincular_la_biblioteca_resumen), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onLinkLibrary) { Text(stringResource(R.string.buscar_coincidencias)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsSection(state: SettingsState, vm: SettingsViewModel) {
    val context = LocalContext.current
    val d = state.downloads
    SwitchOption(stringResource(R.string.descargar_solo_con_wi_fi), stringResource(R.string.si_lo_desactivas_tambien_con_datos), d.onlyWifi) { v ->
        vm.setDownloads { it.copy(onlyWifi = v) }
    }
    SwitchOption(stringResource(R.string.descargar_capitulos_nuevos_automaticamente), stringResource(R.string.al_encontrar_novedades_en_segundo_plano), d.autoDownloadNew) { v ->
        vm.setDownloads { it.copy(autoDownloadNew = v) }
    }
    Text("Descarga anticipada al leer: ${if (d.downloadAhead == 0) "No" else "${d.downloadAhead} sig."}", style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 2, 3, 5).forEach { n ->
            FilterChip(d.downloadAhead == n, { vm.setDownloads { it.copy(downloadAhead = n) } }, label = { Text(if (n == 0) stringResource(R.string.no) else stringResource(R.string.cap_2, n)) })
        }
    }
    Text(stringResource(R.string.descargas_simultaneas, d.maxConcurrent), style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 2, 3, 4).forEach { n ->
            FilterChip(d.maxConcurrent == n, { vm.setDownloads { it.copy(maxConcurrent = n) } }, label = { Text("$n") })
        }
    }

    HorizontalDivider()
    SectionLabel(stringResource(R.string.limpieza_automatica))
    SwitchOption(stringResource(R.string.borrar_lo_ya_leido), stringResource(R.string.libera_espacio_tras_leer_cada_capitulo), d.deleteAfterRead) { v ->
        vm.setDownloads { it.copy(deleteAfterRead = v) }
    }
    if (d.deleteAfterRead) {
        Text(stringResource(R.string.conservar_ultimos_capitulos_leidos_por_serie, d.keepLastReadCount), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..5).forEach { n ->
                FilterChip(d.keepLastReadCount == n, { vm.setDownloads { it.copy(keepLastReadCount = n) } }, label = { Text("$n") })
            }
        }
        SwitchOption(stringResource(R.string.borrar_tambien_capitulos_con_marcador), null, d.deleteBookmarked) { v ->
            vm.setDownloads { it.copy(deleteBookmarked = v) }
        }
    }
    Text(
        "Límite de espacio: ${if (d.maxCacheMb == 0) "Ilimitado" else formatBytes(d.maxCacheMb * 1024L * 1024L)}",
        style = MaterialTheme.typography.bodyMedium,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to stringResource(R.string.sin_limite), 500 to stringResource(R.string.t_500_mb), 1024 to stringResource(R.string.t_1_gb), 2048 to stringResource(R.string.t_2_gb), 5120 to stringResource(R.string.t_5_gb)).forEach { (mb, label) ->
            FilterChip(d.maxCacheMb == mb, { vm.setDownloads { it.copy(maxCacheMb = mb) } }, label = { Text(label) })
        }
    }

    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Espacio usado: ${state.downloadsBytes?.let(::formatBytes) ?: "…"}", Modifier.weight(1f))
        OutlinedButton(onClick = vm::deleteAllDownloads, enabled = (state.downloadsBytes ?: 0) > 0) { Text(stringResource(R.string.borrar_todo)) }
    }
    OutlinedButton(onClick = { vm.clearCache(context) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.limpiar_cache_de_imagenes_y_libros)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataSection(state: SettingsState, vm: SettingsViewModel) {
    val context = LocalContext.current
    SectionLabel(stringResource(R.string.carpeta_del_movil))
    Text(
        stringResource(R.string.los_epub_cbz_y_pdf_que),
        style = MaterialTheme.typography.bodySmall,
    )
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::setFolder) }
    state.folder?.let { Text(stringResource(R.string.vigilando, it), style = MaterialTheme.typography.bodyMedium) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { pickFolder.launch(null) }, enabled = !state.busy) { Text(if (state.folder == null) stringResource(R.string.elegir_carpeta) else stringResource(R.string.cambiar)) }
        if (state.folder != null) {
            OutlinedButton(onClick = vm::scanFolder, enabled = !state.busy) { Text(stringResource(R.string.buscar_ahora)) }
            OutlinedButton(onClick = { vm.setFolder(null) }, enabled = !state.busy) { Text(stringResource(R.string.quitar)) }
        }
    }

    HorizontalDivider()
    SectionLabel(stringResource(R.string.copia_de_seguridad_manual))
    Text(
        stringResource(R.string.biblioteca_progreso_estados_categorias_citas_notas),
        style = MaterialTheme.typography.bodySmall,
    )
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(vm::exportBackup) }
    val restoreBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restoreBackup) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { exportBackup.launch(Backup.fileName()) }, enabled = !state.busy) { Text(stringResource(R.string.crear_copia)) }
        OutlinedButton(onClick = { restoreBackup.launch(arrayOf("*/*")) }, enabled = !state.busy) { Text(stringResource(R.string.restaurar)) }
    }

    HorizontalDivider()
    SectionLabel(stringResource(R.string.copias_automaticas_programadas))
    val ab = state.autoBackup
    val pickBackupFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatchingCancellable {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            vm.setAutoBackup { it.copy(folderUri = uri.toString()) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to stringResource(R.string.no), 6 to stringResource(R.string.t_6_h), 12 to stringResource(R.string.t_12_h), 24 to stringResource(R.string.diario), 48 to stringResource(R.string.t_48_h), 168 to stringResource(R.string.semanal)).forEach { (h, label) ->
            FilterChip(ab.intervalHours == h, { vm.setAutoBackup { it.copy(intervalHours = h) } }, label = { Text(label) })
        }
    }
    if (ab.intervalHours > 0) {
        state.autoBackupFolderName?.let { Text(stringResource(R.string.carpeta, it), style = MaterialTheme.typography.bodyMedium) }
        OutlinedButton(onClick = { pickBackupFolder.launch(null) }) {
            Text(if (ab.folderUri == null) stringResource(R.string.elegir_carpeta_de_copias) else stringResource(R.string.cambiar_carpeta))
        }
        Text(stringResource(R.string.conservar_ultimas_copias, ab.maxBackups), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(2, 5, 10, 20).forEach { n ->
                FilterChip(ab.maxBackups == n, { vm.setAutoBackup { it.copy(maxBackups = n) } }, label = { Text("$n") })
            }
        }
        ab.lastBackupEpochMs?.let { ts ->
            Text(stringResource(R.string.ultima_copia, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ts))), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecuritySection(state: SettingsState, vm: SettingsViewModel) {
    val context = LocalContext.current
    val activity = context as FragmentActivity
    SwitchOption(
        stringResource(R.string.pedir_huella_o_pin_al_abrir),
        stringResource(R.string.usa_el_desbloqueo_del_movil_huella),
        state.security.lock,
    ) { on ->
        when {
            !on -> authenticate(activity, "Quitar el bloqueo") { e -> if (e == null) vm.setSecurity { it.copy(lock = false) } }
            !canLock(activity) -> Toast.makeText(context, "Configura una huella o un PIN en el móvil primero", Toast.LENGTH_LONG).show()
            else -> authenticate(activity, "Activar el bloqueo") { e ->
                if (e == null) { AppLock.unlocked(); vm.setSecurity { it.copy(lock = true) } }
            }
        }
    }
    if (state.security.lock) {
        Text(stringResource(R.string.volver_a_pedirlo_tras), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to stringResource(R.string.siempre), 60 to stringResource(R.string.t_1_min), 300 to stringResource(R.string.t_5_min), 1800 to stringResource(R.string.t_30_min)).forEach { (seconds, label) ->
                FilterChip(state.security.lockAfterSeconds == seconds, { vm.setSecurity { it.copy(lockAfterSeconds = seconds) } }, label = { Text(label) })
            }
        }
        SwitchOption(stringResource(R.string.ocultar_en_apps_recientes_y_bloquear), null, state.security.hideInRecents) { v ->
            vm.setSecurity { it.copy(hideInRecents = v) }
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun SwitchOption(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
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

private fun SwipeAction.label() = when (this) {
    SwipeAction.OFF -> "Desactivar"
    SwipeAction.BOOKMARK -> "Marcador"
    SwipeAction.MARK_READ -> "Leído"
    SwipeAction.DOWNLOAD -> "Descargar"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}
