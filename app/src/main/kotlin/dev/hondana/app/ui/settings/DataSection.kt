package dev.hondana.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.R
import dev.hondana.app.data.DownloadMover
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.ui.components.ActionRow
import dev.hondana.app.ui.components.ChoiceRow
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.OptionRow
import dev.hondana.app.ui.components.RowIcon
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date

/** Copias de seguridad y carpeta de la que se importan libros. */
@Composable
internal fun DataSection(state: SettingsState, vm: SettingsViewModel) {
    val backups = state.autoBackup
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restoreBackup) }
    val pickBackups = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::setBackupFolder) }
    OptionGroup(stringResource(R.string.copias_de_seguridad)) {
        if (!state.canBackUp) row { FolderAccessRow() }
        row {
            ActionRow(
                stringResource(R.string.crear_copia_ahora), stringResource(R.string.biblioteca_progreso_estados_categorias_citas_notas),
                icon = { RowIcon(Icons.Default.Backup) }, enabled = !state.busy && state.canBackUp, arrow = false, onClick = vm::createBackup,
            )
        }
        row { ActionRow(stringResource(R.string.restaurar_una_copia), icon = { RowIcon(Icons.Default.SettingsBackupRestore) }, enabled = !state.busy) { restore.launch(arrayOf("*/*")) } }
        row { ChoiceRow(stringResource(R.string.copias_automaticas), Icons.Default.Timer, intervals(R.string.no), backups.intervalHours) { h -> vm.setAutoBackup { it.copy(intervalHours = h) } } }
        if (backups.intervalHours > 0) {
            row { ChoiceRow(stringResource(R.string.copias_que_se_guardan), Icons.Default.History, listOf(2, 5, 10, 20).map { it to "$it" }, backups.maxBackups) { n -> vm.setAutoBackup { it.copy(maxBackups = n) } } }
        }
        row {
            ActionRow(stringResource(R.string.carpeta_de_las_copias), state.backupFolder, icon = { RowIcon(Icons.Default.Folder) }, enabled = !state.busy) { pickBackups.launch(null) }
        }
        if (backups.folderUri != null) {
            row { ActionRow(stringResource(R.string.volver_a_x, HondanaFolder.BACKUPS_NAME), icon = { RowIcon(Icons.AutoMirrored.Filled.Undo) }, arrow = false) { vm.setBackupFolder(null) } }
        }
    }
    backups.lastError?.let {
        Text(stringResource(R.string.copia_automatica_fallida, it), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    backups.lastBackupEpochMs?.let { at ->
        Hint(stringResource(R.string.ultima_copia, DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(at))))
    }
    val pickImports = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::setFolder) }
    OptionGroup(stringResource(R.string.importar_libros_de_una_carpeta)) {
        row {
            ActionRow(
                title = state.folder ?: stringResource(R.string.elegir_carpeta), subtitle = stringResource(R.string.los_epub_cbz_y_pdf_que),
                icon = { RowIcon(Icons.Default.LibraryAdd) }, enabled = !state.busy,
            ) { pickImports.launch(null) }
        }
        if (state.folder != null) {
            row {
                Row(Modifier.padding(horizontal = 8.dp)) {
                    TextButton(onClick = vm::scanFolder, enabled = !state.busy) { Text(stringResource(R.string.buscar_ahora)) }
                    TextButton(onClick = { vm.setFolder(null) }, enabled = !state.busy) { Text(stringResource(R.string.quitar)) }
                }
            }
        }
    }
}

/** Dónde están las descargas y cómo va el traslado de lo que se bajó antes de tener la carpeta «Hondana». */
@Composable
internal fun DownloadsFolder(state: SettingsState) = OptionGroup(stringResource(R.string.donde_se_guardan)) {
    if (!state.folderAllowed) {
        row { FolderAccessRow() }
    } else {
        row { OptionRow(HondanaFolder.DOWNLOADS_NAME, stringResource(R.string.carpeta_hondana_ventajas), icon = { RowIcon(Icons.Default.FolderSpecial) }) }
    }
    if (state.moving.total > 0) row { Moving(state.moving, Modifier.padding(16.dp)) }
}

/** Android exige este permiso para escribir en la carpeta «Hondana». Se da una sola vez. */
@Composable
private fun FolderAccessRow() {
    val context = LocalContext.current
    ActionRow(
        stringResource(R.string.usar_la_carpeta_hondana), stringResource(R.string.android_pide_acceso_a_todos_los_archivos),
        icon = { RowIcon(Icons.Default.FolderSpecial) }, onClick = context::askForFolder,
    )
}

private fun Context.askForFolder() = startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))

@Composable
private fun Moving(state: DownloadMover.State, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (state.missingBytes > 0) {
        Text(stringResource(R.string.falta_espacio_para_pasar_las_descargas, Formatter.formatShortFileSize(LocalContext.current, state.missingBytes)), color = MaterialTheme.colorScheme.error)
    } else {
        Text(stringResource(R.string.pasando_las_descargas, state.done, state.total))
        LinearProgressIndicator(progress = { state.done / state.total.toFloat() }, modifier = Modifier.fillMaxWidth())
    }
}

/** Se enseña una vez al abrir la app: para qué es la carpeta «Hondana» y, al dar el permiso, cómo va el traslado. */
@Composable
internal fun FolderIntro(folder: HondanaFolder = koinInject(), mover: DownloadMover = koinInject(), settings: SettingsRepository = koinInject()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allowed by folder.access.collectAsStateWithLifecycle()
    val moving by mover.state.collectAsStateWithLifecycle()
    val asked by remember { settings.folderAsked }.collectAsStateWithLifecycle(initialValue = true)
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(asked, allowed) { if (!asked && !allowed) open = true }
    if (!open) return
    val close: () -> Unit = {
        open = false
        scope.launch { settings.setFolderAsked() }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.carpeta_hondana)) },
        text = {
            when {
                !allowed -> Text(stringResource(R.string.carpeta_hondana_explicacion))
                moving.total > 0 -> Moving(moving)
                else -> Text(stringResource(R.string.carpeta_hondana_lista))
            }
        },
        confirmButton = {
            if (allowed) TextButton(onClick = close) { Text(stringResource(R.string.cerrar)) }
            else TextButton(onClick = context::askForFolder) { Text(stringResource(R.string.dar_permiso)) }
        },
        dismissButton = { if (!allowed) TextButton(onClick = close) { Text(stringResource(R.string.ahora_no)) } },
    )
}
