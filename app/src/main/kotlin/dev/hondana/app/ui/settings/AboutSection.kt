package dev.hondana.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.hondana.app.BuildConfig
import dev.hondana.app.R
import dev.hondana.app.data.AppRelease
import dev.hondana.app.data.AppUpdater
import dev.hondana.app.data.CrashReports
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.UpdateState
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import dev.hondana.app.ui.components.BadgeTone
import dev.hondana.app.ui.components.IconBadge
import dev.hondana.app.ui.components.OptionGroup
import dev.hondana.app.ui.components.OptionRow

private const val NEW_TOKEN_URL = "https://github.com/settings/personal-access-tokens/new"

/** Versión instalada, actualizaciones desde GitHub e informe del último fallo. */
@Composable
internal fun AboutSection() {
    val revision = remember { CrashReports.revision() }
    OptionGroup {
        row { OptionRow(stringResource(R.string.app_name), stringResource(R.string.version_x, BuildConfig.VERSION_NAME) + revision?.let { " · $it" }.orEmpty(), icon = { IconBadge(Icons.AutoMirrored.Filled.MenuBook, BadgeTone.PRIMARY) }) }
    }
    OptionGroup(stringResource(R.string.actualizaciones)) { row { Block { Updates() } } }
    OptionGroup(stringResource(R.string.informe_de_fallos)) { row { Block { LastCrash() } } }
}

@Composable
private fun Block(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable
private fun Updates(updater: AppUpdater = koinInject(), settings: SettingsRepository = koinInject()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by updater.state.collectAsStateWithLifecycle()
    val token by remember { settings.updateToken }.collectAsStateWithLifecycle(initialValue = "")
    var editing by remember { mutableStateOf(false) }

    if (editing) {
        TokenForm(onCancel = { editing = false }) { value ->
            scope.launch {
                settings.saveUpdateToken(value)
                editing = false
                updater.check()
            }
        }
        return
    }
    when (val s = state) {
        is UpdateState.Available -> Release(s.release) { updater.install(s.release) }
        is UpdateState.Downloading -> {
            Text(stringResource(R.string.descargando_version, s.release.version))
            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateState.Installing -> {
            Text(stringResource(R.string.instalando_version, s.release.version))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            // Android pide confirmarlo, y si se deja pasar no avisa: sin esto se quedaría así para siempre.
            Text(stringResource(R.string.volver_a_instalar), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { updater.install(s.release) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.volver_a_intentarlo)) }
        }
        UpdateState.Checking -> {
            Text(stringResource(R.string.buscando_actualizacion))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        UpdateState.Idle, UpdateState.UpToDate, is UpdateState.Failed -> {
            when (s) {
                is UpdateState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                UpdateState.UpToDate -> Text(stringResource(R.string.tienes_la_ultima_version))
                else -> Unit
            }
            Button(onClick = { updater.check() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.buscar_actualizacion)) }
            // Con el repositorio público no hace falta: solo se ofrece si ya hay una o si GitHub no deja ver las versiones.
            if (token.isNotBlank()) TextButton(onClick = { editing = true }) { Text(stringResource(R.string.cambiar_la_clave_de_github)) }
            else if (s is UpdateState.Failed && s.noAccess) TextButton(onClick = { editing = true }) { Text(stringResource(R.string.usar_una_clave_de_github)) }
        }
    }
    context.InstallPermission()
}

/** La primera vez Android pide permitir que Hondana instale apps: solo lo usa para actualizarse. */
@Composable
private fun Context.InstallPermission() {
    var allowed by remember { mutableStateOf(packageManager.canRequestPackageInstalls()) }
    LifecycleResumeEffect(Unit) {
        allowed = packageManager.canRequestPackageInstalls()
        onPauseOrDispose { }
    }
    if (allowed) return
    Text(stringResource(R.string.permiso_para_actualizarse), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(
        onClick = { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.dar_permiso)) }
}

@Composable
private fun TokenForm(onCancel: () -> Unit, onSave: (String) -> Unit) {
    val context = LocalContext.current
    var value by remember { mutableStateOf("") }
    Text(stringResource(R.string.clave_de_github_explicacion), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(onClick = { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(NEW_TOKEN_URL)) }, Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.crear_la_clave_en_github))
    }
    Field(stringResource(R.string.clave_de_github), value, secret = true, autofill = ContentType.Password) { value = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSave(value) }, enabled = value.isNotBlank()) { Text(stringResource(R.string.guardar)) }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancelar)) }
    }
}

@Composable
private fun Release(release: AppRelease, onInstall: () -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.version_x, release.version), style = MaterialTheme.typography.titleMedium)
            Notes(release.notes)
            Button(onClick = onInstall, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.descargar_e_instalar, Formatter.formatShortFileSize(context, release.size)))
            }
        }
    }
}

/** Las notas de la versión vienen en Markdown: bastan los títulos y las listas. */
@Composable
private fun Notes(notes: String) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    releaseLines(notes).forEach { (text, heading) ->
        Text(
            text,
            style = if (heading) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
            fontWeight = if (heading) FontWeight.Bold else null,
        )
    }
}

/** Líneas que enseñar de unas notas en Markdown y si son un título. Se quitan los enlaces y las marcas. */
internal fun releaseLines(markdown: String): List<Pair<String, Boolean>> =
    markdown.lines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("<") && !it.startsWith("```") }.map { line ->
        val plain = line.replace(Regex("""\[([^\]]*)]\([^)]*\)"""), "$1").replace(Regex("""\*\*|`|__"""), "")
        when {
            line.startsWith("#") -> plain.trimStart('#', ' ') to true
            line.startsWith("- ") || line.startsWith("* ") -> "• ${plain.drop(2).trim()}" to false
            else -> plain to false
        }
    }

@Composable
private fun LastCrash() {
    val context = LocalContext.current
    val reports = remember { CrashReports(context.applicationContext) }
    var report by remember { mutableStateOf(reports.last()) }
    if (report == null) {
        Text(stringResource(R.string.no_ha_habido_fallos), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text(stringResource(R.string.ultimo_fallo, DateUtils.getRelativeTimeSpanString(reports.lastAt()).toString()))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { context.startActivity(reports.shareIntent()) }) { Text(stringResource(R.string.compartir_informe)) }
        TextButton(onClick = { reports.delete(); report = null }) { Text(stringResource(R.string.borrar)) }
    }
}
