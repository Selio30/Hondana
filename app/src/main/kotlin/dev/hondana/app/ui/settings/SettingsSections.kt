package dev.hondana.app.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwipeLeft
import androidx.compose.material.icons.filled.SwipeRight
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material.icons.filled.TabUnselected
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.hondana.app.R
import dev.hondana.app.data.AppPalette
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.VoicesState
import dev.hondana.app.data.SuwayomiVisibility
import dev.hondana.app.data.SwipeAction
import dev.hondana.app.data.ThemeMode
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.data.AppLock
import dev.hondana.app.ui.authenticate
import dev.hondana.app.ui.canLock
import dev.hondana.app.ui.components.ActionRow
import dev.hondana.app.ui.components.BadgeTone
import dev.hondana.app.ui.components.ChoiceRow
import dev.hondana.app.ui.components.ConfirmDialog
import dev.hondana.app.ui.components.IconBadge
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.OptionRow
import dev.hondana.app.ui.components.RowIcon
import dev.hondana.app.ui.components.SliderRow
import dev.hondana.app.ui.components.SwitchRow
import dev.hondana.app.ui.components.TrackerBadge
import dev.hondana.app.ui.reader.NaturalActions
import dev.hondana.app.ui.reader.VoiceSheet
import dev.hondana.app.ui.reader.label
import dev.hondana.app.ui.reader.naturalName
import dev.hondana.app.ui.reader.naturalNumber
import dev.hondana.app.ui.reader.voiceFor
import dev.hondana.app.ui.theme.schemeFor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.hondana.core.model.ReadingMode

@Composable
internal fun AppearanceSection(state: SettingsState, vm: SettingsViewModel) {
    val app = state.app
    OptionGroup(stringResource(R.string.modo_de_tema)) {
        row { ThemePicker(app.themeMode) { mode -> vm.setApp { it.copy(themeMode = mode) } } }
        row {
            SwitchRow(stringResource(R.string.negro_puro_amoled), stringResource(R.string.fondo_negro_absoluto_en_modo_oscuro), Icons.Default.Contrast, app.amoled) { v ->
                vm.setApp { it.copy(amoled = v) }
            }
        }
    }
    OptionGroup(stringResource(R.string.paleta_de_colores)) {
        row { PalettePicker(app.palette) { palette -> vm.setApp { it.copy(palette = palette) } } }
        row {
            SwitchRow(stringResource(R.string.color_de_acento_desde_la_portada), stringResource(R.string.adapta_la_ficha_de_serie_al), Icons.Default.ColorLens, app.dynamicCoverColor) { v ->
                vm.setApp { it.copy(dynamicCoverColor = v) }
            }
        }
    }
}

@Composable
private fun ThemePicker(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) = Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    listOf(
        Triple(ThemeMode.SYSTEM, Icons.Default.BrightnessAuto, R.string.sistema),
        Triple(ThemeMode.LIGHT, Icons.Default.LightMode, R.string.claro),
        Triple(ThemeMode.DARK, Icons.Default.DarkMode, R.string.oscuro),
    ).forEach { (mode, icon, label) ->
        val on = mode == selected
        val shape = RoundedCornerShape(16.dp)
        Surface(
            shape = shape,
            color = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).clip(shape).selectable(selected = on, role = Role.RadioButton) { onSelect(mode) },
        ) {
            Column(Modifier.padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null)
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PalettePicker(selected: AppPalette, onSelect: (AppPalette) -> Unit) = FlowRow(
    Modifier.fillMaxWidth().padding(vertical = 16.dp),
    horizontalArrangement = Arrangement.SpaceEvenly,
    verticalArrangement = Arrangement.spacedBy(16.dp),
    maxItemsInEachRow = 3,
) {
    listOf(
        AppPalette.DYNAMIC to R.string.dinamico, AppPalette.INDIGO to R.string.indigo, AppPalette.TACHIYOMI to R.string.mihon_azul,
        AppPalette.MIDNIGHT_DUSK to R.string.midnight_dusk, AppPalette.STRAWBERRY to R.string.fresa, AppPalette.GREEN_APPLE to R.string.manzana_verde,
    ).forEach { (palette, label) ->
        val scheme = schemeFor(palette)
        val on = palette == selected
        Column(
            Modifier.weight(1f).clip(MaterialTheme.shapes.medium).selectable(selected = on, role = Role.RadioButton) { onSelect(palette) }.padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                if (on) Icon(Icons.Default.Check, null, tint = scheme.onPrimary)
            }
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibrarySection(state: SettingsState, vm: SettingsViewModel) {
    val context = LocalContext.current
    val lib = state.library
    val app = state.app
    val updates = state.updates
    val auto = stringResource(R.string.auto)
    OptionGroup(stringResource(R.string.inicio_y_visualizacion)) {
        row {
            SwitchRow(stringResource(R.string.abrir_el_ultimo_libro_al_iniciar), stringResource(R.string.continua_directamente_la_ultima_serie_leida), Icons.Default.PlayArrow, app.openLastOnStart) { v ->
                vm.setApp { it.copy(openLastOnStart = v) }
            }
        }
        row { SwitchRow(stringResource(R.string.pestanas_deslizables_de_categorias), null, Icons.Default.Tab, lib.categoryTabs) { v -> vm.setLibrary { it.copy(categoryTabs = v) } } }
        if (lib.categoryTabs) {
            row { SwitchRow(stringResource(R.string.mostrar_numero_de_series_en_pestanas), null, Icons.Default.TabUnselected, lib.showTabCount) { v -> vm.setLibrary { it.copy(showTabCount = v) } } }
        }
        row {
            ChoiceRow(
                title = stringResource(R.string.series_de_suwayomi),
                icon = Icons.Default.LocalLibrary,
                options = listOf(
                    SuwayomiVisibility.HIDDEN to stringResource(R.string.ocultar),
                    SuwayomiVisibility.MISSING_IN_KAVITA to stringResource(R.string.solo_las_que_no_estan_en),
                    SuwayomiVisibility.ALL to stringResource(R.string.mostrar_todas),
                ),
                selected = lib.suwayomi,
                detail = stringResource(R.string.si_suwayomi_descarga_a_la_carpeta),
            ) { mode -> vm.setLibrary { it.copy(suwayomi = mode) } }
        }
    }
    OptionGroup(stringResource(R.string.columnas)) {
        row {
            SliderRow(stringResource(R.string.en_vertical), if (lib.columnsPortrait == 0) auto else "${lib.columnsPortrait}", Icons.Default.ViewColumn, lib.columnsPortrait.toFloat(), 0f..6f, 5) { v ->
                vm.setLibrary { it.copy(columnsPortrait = v.toInt()) }
            }
        }
        row {
            SliderRow(stringResource(R.string.en_horizontal), if (lib.columnsLandscape == 0) auto else "${lib.columnsLandscape}", Icons.Default.Tablet, lib.columnsLandscape.toFloat(), 0f..8f, 7) { v ->
                vm.setLibrary { it.copy(columnsLandscape = v.toInt()) }
            }
        }
    }
    val actions = SwipeAction.entries.map { it to it.label() }
    OptionGroup(stringResource(R.string.gestos_al_deslizar_un_capitulo)) {
        row { ChoiceRow(stringResource(R.string.deslizar_a_la_derecha), Icons.Default.SwipeRight, actions, app.chapterSwipeStart) { a -> vm.setApp { it.copy(chapterSwipeStart = a) } } }
        row { ChoiceRow(stringResource(R.string.deslizar_a_la_izquierda), Icons.Default.SwipeLeft, actions, app.chapterSwipeEnd) { a -> vm.setApp { it.copy(chapterSwipeEnd = a) } } }
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    OptionGroup(stringResource(R.string.comprobacion_de_capitulos_nuevos)) {
        row {
            ChoiceRow(stringResource(R.string.cada_cuanto), Icons.Default.NewReleases, intervals(R.string.nunca), updates.intervalHours) { hours ->
                vm.setUpdates { it.copy(intervalHours = hours) }
                if (hours > 0 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        if (updates.intervalHours > 0) {
            row { SwitchRow(stringResource(R.string.solo_con_wi_fi), null, Icons.Default.Wifi, updates.onlyWifi) { v -> vm.setUpdates { it.copy(onlyWifi = v) } } }
            row { SwitchRow(stringResource(R.string.solo_mientras_carga), null, Icons.Default.BatteryChargingFull, updates.onlyCharging) { v -> vm.setUpdates { it.copy(onlyCharging = v) } } }
            row { SwitchRow(stringResource(R.string.solo_series_ya_empezadas), null, Icons.Default.AutoStories, updates.onlyStarted) { v -> vm.setUpdates { it.copy(onlyStarted = v) } } }
            row {
                SwitchRow(stringResource(R.string.saltar_series_terminadas), stringResource(R.string.finalizadas_en_el_servidor_o_marcadas), Icons.Default.DoneAll, updates.skipCompleted) { v ->
                    vm.setUpdates { it.copy(skipCompleted = v) }
                }
            }
            if (state.categories.isNotEmpty()) {
                row {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.categorias_a_comprobar_ninguna_todas), style = MaterialTheme.typography.bodyLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.categories.forEach { cat ->
                                val included = cat.id in updates.includedCategoryIds
                                FilterChip(
                                    selected = included,
                                    onClick = { vm.setUpdates { it.copy(includedCategoryIds = if (included) it.includedCategoryIds - cat.id else it.includedCategoryIds + cat.id) } },
                                    label = { Text(cat.name) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun intervals(never: Int) = listOf(
    0 to stringResource(never), 6 to stringResource(R.string.t_6_h), 12 to stringResource(R.string.t_12_h),
    24 to stringResource(R.string.diario), 48 to stringResource(R.string.t_48_h), 168 to stringResource(R.string.semanal),
)

@Composable
internal fun ReaderSection(state: SettingsState, vm: SettingsViewModel) {
    OptionGroup(stringResource(R.string.manga_comic)) {
        row {
            ChoiceRow(
                stringResource(R.string.sentido_de_lectura), Icons.Default.SwapHoriz, ReadingMode.entries.map { it to it.label() }, state.manga.defaultMode,
                detail = stringResource(R.string.sentido_de_lectura_detalle),
            ) { v -> vm.setManga { it.copy(defaultMode = v) } }
        }
        row { SwitchRow(stringResource(R.string.recortar_bordes_blancos_o_negros), null, Icons.Default.Crop, state.manga.cropBorders) { v -> vm.setManga { it.copy(cropBorders = v) } } }
        row { SwitchRow(stringResource(R.string.modo_e_ink), stringResource(R.string.sin_animaciones_y_con_fondo_blanco), Icons.Default.Contrast, state.manga.eink) { v -> vm.setManga { it.copy(eink = v) } } }
    }
    OptionGroup(stringResource(R.string.novela_ligera_epub)) {
        row {
            SwitchRow(stringResource(R.string.respetar_colores_del_libro), stringResource(R.string.conserva_colores_de_dialogos_o_nombres), Icons.Default.ColorLens, state.book.keepBookColors) { v ->
                vm.setBook { it.copy(keepBookColors = v) }
            }
        }
        row { SwitchRow(stringResource(R.string.brillo_por_arrastre_en_el_borde), null, Icons.Default.BrightnessMedium, state.book.brightnessEdge) { v -> vm.setBook { it.copy(brightnessEdge = v) } } }
        row { VoiceSetting(state.book, vm) }
    }
    Hint(stringResource(R.string.el_resto_de_opciones_orientacion_fondo))
}

/** Con qué voz se escuchan las novelas, y desde aquí se bajan las naturales sin tener que abrir un libro. */
@Composable
private fun VoiceSetting(book: BookSettings, vm: SettingsViewModel) {
    val context = LocalContext.current
    val voices = vm.naturalVoices
    val natural by voices.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    // La que se oye en los libros en el idioma del móvil, que puede ser una que se eligiera escuchando uno.
    val voice = book.voiceFor(LocalConfiguration.current.locales[0].language, natural = natural == VoicesState.Ready)
    val number = naturalNumber(voice)
    val detail = when (val state = natural) {
        is VoicesState.Downloading -> stringResource(R.string.bajando_las_voces_naturales, (state.progress * 100).toInt())
        VoicesState.Ready -> if (number != null) naturalName(number) else stringResource(R.string.la_del_movil)
        else -> stringResource(R.string.la_del_movil_y_hay_naturales)
    }
    OptionRow(
        stringResource(R.string.voz_para_escuchar),
        detail,
        icon = { RowIcon(Icons.Default.RecordVoiceOver) },
        subtitleColor = if (natural == VoicesState.Ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clickable { open = true },
    )
    if (open) {
        VoiceSheet(
            intro = stringResource(R.string.toca_una_voz_para_oir_una_muestra),
            voice = voice,
            phone = emptyList(),
            natural = natural,
            naturalSize = voices.size,
            actions = NaturalActions(voices::download, voices::cancel, vm::deleteNaturalVoices, onMobileData = { voices.onMobileData }),
            onSelect = vm::setVoice,
            onMore = { runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) } },
            onDismiss = { open = false; vm.stopSample() },
        )
    }
}

@Composable
internal fun Hint(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ServersSection(state: SettingsState, vm: SettingsViewModel, onLinkLibrary: () -> Unit) {
    val context = LocalContext.current
    val f = state.form
    // Una abierta como mucho: los campos solo se ven al ir a cambiarlos.
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    fun toggle(id: String) {
        open = if (open == id) null else id
    }
    var loggingIn by remember { mutableStateOf(false) }
    if (loggingIn) LoginDialog(stringResource(R.string.mangaupdates), onDismiss = { loggingIn = false }) { user, password -> loggingIn = false; vm.mangaUpdatesLogin(user, password) }

    OptionGroup(stringResource(R.string.servidores)) {
        row {
            ServerRow(stringResource(R.string.kavita), f.kavitaUrl, Icons.AutoMirrored.Filled.MenuBook, BadgeTone.PRIMARY, open == KAVITA, { toggle(KAVITA) }) {
                Field(stringResource(R.string.url), f.kavitaUrl, stringResource(R.string.ejemplo_url_kavita), address = true) { v -> vm.edit { it.copy(kavitaUrl = v) } }
                Field(stringResource(R.string.api_key), f.kavitaApiKey, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(kavitaApiKey = v) } }
                SaveButton(vm)
            }
        }
        row {
            ServerRow(stringResource(R.string.suwayomi_server), f.suwayomiUrl, Icons.Default.CloudDownload, BadgeTone.SECONDARY, open == SUWAYOMI, { toggle(SUWAYOMI) }) {
                Field(stringResource(R.string.url), f.suwayomiUrl, stringResource(R.string.ejemplo_url_suwayomi), address = true) { v -> vm.edit { it.copy(suwayomiUrl = v) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("LOGIN" to stringResource(R.string.login_simple_ui), "BASIC_AUTH" to stringResource(R.string.basic_auth)).forEach { (mode, label) ->
                        FilterChip(f.suwayomiAuth == mode, { vm.edit { it.copy(suwayomiAuth = mode) } }, label = { Text(label) })
                    }
                }
                Field(stringResource(R.string.usuario_vacio_si_no_hay_autenticacion), f.suwayomiUser, autofill = ContentType.Username) { v -> vm.edit { it.copy(suwayomiUser = v) } }
                Field(stringResource(R.string.contrasena), f.suwayomiPassword, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(suwayomiPassword = v) } }
                SaveButton(vm)
            }
        }
        row {
            ServerRow(stringResource(R.string.buscador_manga_add), f.finderUrl, Icons.Default.TravelExplore, BadgeTone.SECONDARY, open == FINDER, { toggle(FINDER) }) {
                Field(stringResource(R.string.url), f.finderUrl, address = true) { v -> vm.edit { it.copy(finderUrl = v) } }
                Field(stringResource(R.string.usuario), f.finderUser, autofill = ContentType.Username) { v -> vm.edit { it.copy(finderUser = v) } }
                Field(stringResource(R.string.contrasena), f.finderPassword, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(finderPassword = v) } }
                SaveButton(vm)
            }
        }
        row {
            ServerRow(stringResource(R.string.registro_de_lectura), f.registryUrl, Icons.Default.History, BadgeTone.SECONDARY, open == REGISTRY, { toggle(REGISTRY) }) {
                Hint(stringResource(R.string.registro_de_lectura_explicacion))
                Field(stringResource(R.string.url), f.registryUrl, address = true) { v -> vm.edit { it.copy(registryUrl = v) } }
                Field(stringResource(R.string.clave), f.registryKey, secret = true, autofill = ContentType.Password) { v -> vm.edit { it.copy(registryKey = v) } }
                SaveButton(vm)
            }
        }
    }
    fun browse(url: String) = CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
    OptionGroup(stringResource(R.string.cuentas_de_seguimiento)) {
        row {
            AccountRow(TrackRepository.MAL, stringResource(R.string.myanimelist), state.malConfigured, state.malLoggedIn, state.linked[TrackRepository.MAL] ?: 0, { browse(vm.malAuthUrl()) }, vm::malLogout)
        }
        row {
            AccountRow(TrackRepository.ANILIST, stringResource(R.string.anilist), state.aniListConfigured, state.aniListLoggedIn, state.linked[TrackRepository.ANILIST] ?: 0, { browse(vm.aniListAuthUrl()) }, vm::aniListLogout)
        }
        row {
            AccountRow(TrackRepository.MANGAUPDATES, stringResource(R.string.mangaupdates), true, state.mangaUpdatesLoggedIn, state.linked[TrackRepository.MANGAUPDATES] ?: 0, { loggingIn = true }, vm::mangaUpdatesLogout)
        }
        if (state.malLoggedIn || state.aniListLoggedIn || state.mangaUpdatesLoggedIn) {
            row {
                ActionRow(stringResource(R.string.vincular_la_biblioteca), stringResource(R.string.vincular_la_biblioteca_resumen), icon = { IconBadge(Icons.Default.Link) }, onClick = onLinkLibrary)
            }
        }
    }
}

private const val KAVITA = "kavita"
private const val SUWAYOMI = "suwayomi"
private const val FINDER = "finder"
private const val REGISTRY = "registry"

/** Un servidor: si está puesto y dónde. Al tocarlo se abren sus campos. */
@Composable
private fun ServerRow(name: String, url: String, icon: ImageVector, tone: BadgeTone, open: Boolean, onToggle: () -> Unit, fields: @Composable ColumnScope.() -> Unit) = Column {
    val configured = url.isNotBlank()
    OptionRow(
        title = name,
        subtitle = if (configured) url.substringAfter("://").trimEnd('/') else stringResource(R.string.sin_configurar),
        icon = { IconBadge(icon, if (configured) tone else BadgeTone.NEUTRAL) },
        modifier = Modifier.clickable(onClick = onToggle),
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (configured) Icon(Icons.Default.Check, stringResource(R.string.configurado), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
    AnimatedVisibility(open) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = fields)
    }
}

@Composable
private fun SaveButton(vm: SettingsViewModel) {
    val autofill = LocalAutofillManager.current
    Button(onClick = { autofill?.commit(); vm.saveAndTest() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.guardar_y_probar_conexion)) }
}

/** MangaUpdates no tiene una página en la que entrar y volver a la app, como los otros: pide usuario y contraseña. */
@Composable
internal fun LoginDialog(name: String, onDismiss: () -> Unit, onLogin: (user: String, password: String) -> Unit) {
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val autofill = LocalAutofillManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.entrar_en, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(stringResource(R.string.usuario), user, autofill = ContentType.Username) { user = it }
                Field(stringResource(R.string.contrasena), password, secret = true, autofill = ContentType.Password) { password = it }
                Text(stringResource(R.string.la_contrasena_no_se_guarda), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { autofill?.commit(); onLogin(user, password) }, enabled = user.isNotBlank() && password.isNotEmpty()) { Text(stringResource(R.string.entrar)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancelar)) } },
    )
}

/** Una cuenta de seguimiento: si hay sesión y cuántas series tiene vinculadas. */
@Composable
private fun AccountRow(id: String, name: String, available: Boolean, loggedIn: Boolean, linked: Int, onLogin: () -> Unit, onLogout: () -> Unit) = OptionRow(
    title = name,
    subtitle = when {
        !available -> stringResource(R.string.no_disponible_en_esta_version)
        loggedIn -> stringResource(R.string.sesion_iniciada_x, pluralStringResource(R.plurals.series_vinculadas, linked, linked))
        else -> stringResource(R.string.sin_sesion)
    },
    icon = { TrackerBadge(id) },
    trailing = {
        when {
            !available -> Unit
            loggedIn -> TextButton(onClick = onLogout) { Text(stringResource(R.string.salir)) }
            else -> FilledTonalButton(onClick = onLogin) { Text(stringResource(R.string.conectar)) }
        }
    },
)

@Composable
internal fun DownloadsSection(state: SettingsState, vm: SettingsViewModel) {
    val d = state.downloads
    val no = stringResource(R.string.no)
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmOutside by remember { mutableStateOf(false) }
    val outside = state.downloadsOutside.map { (title, count) -> "$title: " + pluralStringResource(R.plurals.capitulos, count, count) }.joinToString(" · ")
    OptionGroup(stringResource(R.string.descargas)) {
        row { SwitchRow(stringResource(R.string.descargar_solo_con_wi_fi), stringResource(R.string.si_lo_desactivas_tambien_con_datos), Icons.Default.Wifi, d.onlyWifi) { v -> vm.setDownloads { it.copy(onlyWifi = v) } } }
        row {
            SwitchRow(stringResource(R.string.descargar_capitulos_nuevos_automaticamente), stringResource(R.string.al_encontrar_novedades_en_segundo_plano), Icons.Default.NewReleases, d.autoDownloadNew) { v ->
                vm.setDownloads { it.copy(autoDownloadNew = v) }
            }
        }
        row {
            val options = listOf(0 to no) + listOf(2, 3, 5).map { it to stringResource(R.string.cap_2, it) }
            ChoiceRow(stringResource(R.string.descarga_anticipada_al_leer), Icons.Default.FastForward, options, d.downloadAhead) { n -> vm.setDownloads { it.copy(downloadAhead = n) } }
        }
        row { ChoiceRow(stringResource(R.string.a_la_vez), Icons.Default.SyncAlt, (1..4).map { it to "$it" }, d.maxConcurrent) { n -> vm.setDownloads { it.copy(maxConcurrent = n) } } }
    }
    OptionGroup(stringResource(R.string.limpieza_automatica)) {
        row {
            SwitchRow(stringResource(R.string.borrar_lo_ya_leido), stringResource(R.string.libera_espacio_tras_leer_cada_capitulo), Icons.Default.DeleteSweep, d.deleteAfterRead) { v ->
                vm.setDownloads { it.copy(deleteAfterRead = v) }
            }
        }
        if (d.deleteAfterRead) {
            row {
                ChoiceRow(stringResource(R.string.conservar_los_ultimos_leidos), Icons.Default.History, (1..5).map { it to "$it" }, d.keepLastReadCount) { n -> vm.setDownloads { it.copy(keepLastReadCount = n) } }
            }
            row { SwitchRow(stringResource(R.string.borrar_tambien_capitulos_con_marcador), null, Icons.Default.BookmarkAdded, d.deleteBookmarked) { v -> vm.setDownloads { it.copy(deleteBookmarked = v) } } }
        }
        row {
            val limits = listOf(0 to stringResource(R.string.sin_limite), 500 to stringResource(R.string.t_500_mb), 1024 to stringResource(R.string.t_1_gb), 2048 to stringResource(R.string.t_2_gb), 5120 to stringResource(R.string.t_5_gb))
            ChoiceRow(stringResource(R.string.limite_de_espacio), Icons.Default.SdStorage, limits, d.maxCacheMb) { mb -> vm.setDownloads { it.copy(maxCacheMb = mb) } }
        }
    }
    DownloadsFolder(state)
    OptionGroup(stringResource(R.string.espacio)) {
        row {
            OptionRow(
                title = stringResource(R.string.capitulos_descargados),
                subtitle = state.downloadsBytes?.let(::formatBytes) ?: "…",
                icon = { RowIcon(Icons.Default.SaveAlt) },
                trailing = { TextButton(onClick = { confirmDelete = true }, enabled = !state.busy && (state.downloadsBytes ?: 0) > 0) { Text(stringResource(R.string.borrar_todo)) } },
            )
        }
        if (outside.isNotEmpty()) row {
            OptionRow(
                title = stringResource(R.string.de_series_que_ya_no_estan),
                subtitle = outside,
                icon = { RowIcon(Icons.Default.LinkOff) },
                trailing = { TextButton(onClick = { confirmOutside = true }, enabled = !state.busy) { Text(stringResource(R.string.borrar)) } },
            )
        }
        row { ActionRow(stringResource(R.string.limpiar_cache_de_imagenes_y_libros), icon = { RowIcon(Icons.Default.CleaningServices) }, arrow = false) { vm.clearCache() } }
    }
    if (confirmDelete) {
        ConfirmDialog(
            stringResource(R.string.borrar_todas_las_descargas), stringResource(R.string.borrar_todas_las_descargas_detalle, formatBytes(state.downloadsBytes ?: 0)),
            stringResource(R.string.borrar_todo), onConfirm = { vm.deleteAllDownloads() }, onDismiss = { confirmDelete = false },
        )
    }
    if (confirmOutside) {
        ConfirmDialog(
            stringResource(R.string.borrar_lo_de_series_que_ya_no_estan), stringResource(R.string.borrar_lo_de_series_que_ya_no_estan_detalle, outside),
            stringResource(R.string.borrar), onConfirm = { vm.deleteDownloadsOutside() }, onDismiss = { confirmOutside = false },
        )
    }
}

@Composable
internal fun SecuritySection(state: SettingsState, vm: SettingsViewModel) {
    val context = LocalContext.current
    val activity = context as FragmentActivity
    OptionGroup(stringResource(R.string.bloqueo)) {
        row {
            SwitchRow(stringResource(R.string.pedir_huella_o_pin_al_abrir), stringResource(R.string.usa_el_desbloqueo_del_movil_huella), Icons.Default.Fingerprint, state.security.lock) { on ->
                when {
                    !on -> authenticate(activity, "Quitar el bloqueo") { e -> if (e == null) vm.setSecurity { it.copy(lock = false) } }
                    !canLock(activity) -> Toast.makeText(context, "Configura una huella o un PIN en el móvil primero", Toast.LENGTH_LONG).show()
                    else -> authenticate(activity, "Activar el bloqueo") { e -> if (e == null) { AppLock.unlocked(); vm.setSecurity { it.copy(lock = true) } } }
                }
            }
        }
        if (state.security.lock) {
            row {
                val times = listOf(0 to stringResource(R.string.siempre), 60 to stringResource(R.string.t_1_min), 300 to stringResource(R.string.t_5_min), 1800 to stringResource(R.string.t_30_min))
                ChoiceRow(stringResource(R.string.volver_a_pedirlo_tras), Icons.Default.Timer, times, state.security.lockAfterSeconds) { s -> vm.setSecurity { it.copy(lockAfterSeconds = s) } }
            }
            row { SwitchRow(stringResource(R.string.ocultar_en_apps_recientes_y_bloquear), null, Icons.Default.VisibilityOff, state.security.hideInRecents) { v -> vm.setSecurity { it.copy(hideInRecents = v) } } }
        }
    }
}

private fun SwipeAction.label() = when (this) {
    SwipeAction.OFF -> "Desactivar"
    SwipeAction.BOOKMARK -> "Marcador"
    SwipeAction.MARK_READ -> "Leído"
    SwipeAction.DOWNLOAD -> "Descargar"
}
