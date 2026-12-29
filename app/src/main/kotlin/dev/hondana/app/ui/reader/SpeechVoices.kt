package dev.hondana.app.ui.reader

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.VoicesState
import dev.hondana.app.speech.NaturalEngine
import dev.hondana.app.speech.SpeechLanguage
import dev.hondana.app.ui.components.ConfirmDialog
import dev.hondana.app.ui.components.HondanaSheet
import dev.hondana.app.ui.settings.formatBytes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.readium.navigator.media.tts.android.AndroidTtsEngine
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Language
import java.util.Locale

/** Voz del móvil que se puede elegir para leer en voz alta. */
data class SpeechVoice(
    val id: String,
    /** Idioma con región («es-ES»). */
    val language: String,
    /** Las voces de Google solo tienen un código: se numeran. null = usar [id] como nombre. */
    val number: Int?,
    val region: String,
    /** Se genera en internet: suele sonar mejor, pero sin conexión no funciona. */
    val needsNetwork: Boolean,
)

/** Lo que se guarda cuando se elige a propósito la voz predeterminada del móvil. Si no se ha elegido nada, no se guarda nada. */
internal const val PHONE_DEFAULT = ""

/** Las voces naturales se guardan como «natural-0». */
internal fun naturalId(number: Int): String = "natural-$number"

/** Qué voz natural es [id], o null si es del móvil. */
internal fun naturalNumber(id: String?): Int? = id?.substringAfter("natural-", "")?.toIntOrNull()?.takeIf { it in 0 until NaturalEngine.VOICES }

/**
 * Con qué voz se lee un libro en [language]: la que se eligió escuchando otro en ese idioma; si no, la de los ajustes, y si tampoco, la
 * primera de las naturales. Las dos últimas, cuando las naturales están en el móvil ([natural]) y saben ese idioma. null = la predeterminada.
 */
internal fun BookSettings.voiceFor(language: String, natural: Boolean): String? {
    val own = ttsVoices[language]
    return when {
        own != null -> own.takeIf { it != PHONE_DEFAULT }
        ttsVoice == PHONE_DEFAULT || !natural || language !in SpeechLanguage.SPOKEN -> null
        else -> ttsVoice ?: naturalId(0)
    }
}

/** Recién bajadas las naturales, leen en todos los idiomas que saben, aunque antes se hubiera elegido una del móvil. */
internal fun BookSettings.withNaturalVoices(): BookSettings = copy(ttsVoices = ttsVoices - SpeechLanguage.SPOKEN, ttsVoice = ttsVoice?.takeIf { naturalNumber(it) != null })

/** Ya no están: que no quede elegida ninguna. */
internal fun BookSettings.withoutNaturalVoices(): BookSettings =
    copy(ttsVoices = ttsVoices.filterValues { naturalNumber(it) == null }, ttsVoice = ttsVoice?.takeIf { naturalNumber(it) == null })

/** Las del móvil, sin ponerlas a leer: hacen falta en la lista cuando quien lee es una natural. */
@OptIn(ExperimentalReadiumApi::class)
internal suspend fun phoneVoices(context: Context): List<AndroidTtsEngine.Voice> = withContext(Dispatchers.Main) {
    val ready = CompletableDeferred<Boolean>()
    val engine = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
    try {
        if (withTimeoutOrNull(ENGINE_MS) { ready.await() } != true) return@withContext emptyList()
        withContext(Dispatchers.IO) {
            engine.voices.orEmpty().map {
                AndroidTtsEngine.Voice(AndroidTtsEngine.Voice.Id(it.name), Language(it.locale), AndroidTtsEngine.Voice.Quality.Normal, it.isNetworkConnectionRequired)
            }
        }
    } finally {
        engine.shutdown()
    }
}

private const val ENGINE_MS = 5_000L

/** Idioma del libro sin la región («es»); si no lo dice, el del móvil. */
internal fun speechLanguage(publication: Publication): String =
    (publication.metadata.language ?: Language(Locale.getDefault())).removeRegion().code

private val GOOGLE_VOICE = Regex("""\w{2,3}-\w{2,3}-x-(\w+)-(?:local|network)""")

private fun speaker(id: String): String? = GOOGLE_VOICE.matchEntire(id)?.groupValues?.get(1)

/** Voces en alguno de los [languages], primero las de la región del móvil. */
@OptIn(ExperimentalReadiumApi::class)
internal fun speechVoices(available: Collection<AndroidTtsEngine.Voice>, languages: Set<String>, phone: Locale = Locale.getDefault()): List<SpeechVoice> =
    available
        // «es-ES-language» es la predeterminada de cada idioma, que ya tiene su propia opción.
        .filter { it.language.removeRegion().code in languages && !it.id.value.endsWith("-language") }
        .groupBy { it.language.locale }
        .flatMap { (locale, voices) ->
            val speakers = voices.mapNotNull { speaker(it.id.value) }.distinct().sorted()
            voices.map { voice ->
                SpeechVoice(
                    id = voice.id.value,
                    language = voice.language.code,
                    number = speaker(voice.id.value)?.let { speakers.indexOf(it) + 1 },
                    region = locale.getDisplayCountry(phone).ifEmpty { locale.getDisplayLanguage(phone) },
                    needsNetwork = voice.requiresNetwork,
                )
            }
        }
        .sortedWith(
            compareBy(
                { Language(it.language).locale.country != phone.country },
                { it.region },
                { it.number ?: Int.MAX_VALUE },
                { if (it.number == null) it.id else "" },
                { !it.needsNetwork },
            ),
        )

/** Lo que se puede hacer con las voces naturales: bajarlas, dejar de bajarlas o quitarlas. */
internal class NaturalActions(val onDownload: () -> Unit, val onCancel: () -> Unit, val onDelete: () -> Unit, /** ¿Bajarlas ahora gastaría datos? */ val onMobileData: () -> Boolean)

/**
 * Elegir la voz de la lectura en voz alta, escuchando un libro o desde los ajustes. Al tocar una se oye, para compararlas: [intro] dice qué.
 * [voice]: la elegida; null, la predeterminada del móvil. [phone]: las demás del móvil.
 */
@Composable
internal fun VoiceSheet(
    intro: String,
    voice: String?,
    phone: List<SpeechVoice>,
    natural: VoicesState,
    naturalSize: Long,
    actions: NaturalActions,
    onSelect: (String?) -> Unit,
    onMore: () -> Unit,
    onDismiss: () -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf<Ask?>(null) }
    HondanaSheet(onDismiss) {
        LazyColumn(Modifier.navigationBarsPadding()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.voz), style = MaterialTheme.typography.titleLarge)
                    Text(
                        intro,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (natural == VoicesState.Ready) {
                item { VoiceHeader(stringResource(R.string.voces_naturales)) }
                items(NaturalEngine.VOICES, key = { naturalId(it) }) { number ->
                    VoiceRow(naturalName(number), null, voice == naturalId(number)) { onSelect(naturalId(number)) }
                }
                item {
                    TextButton(onClick = { asking = Ask.DELETE }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.quitar_voces_naturales, formatBytes(naturalSize)))
                    }
                }
            } else {
                item {
                    NaturalOffer(natural, naturalSize, onCancel = actions.onCancel) {
                        if (actions.onMobileData()) asking = Ask.MOBILE_DATA else actions.onDownload()
                    }
                }
            }
            item { VoiceHeader(stringResource(R.string.voces_del_movil)) }
            item { VoiceRow(stringResource(R.string.voz_predeterminada_del_movil), null, voice == null) { onSelect(null) } }
            items(phone, key = { it.id }) { one ->
                VoiceRow(
                    title = one.number?.let { stringResource(R.string.voz_n_region, it, one.region) } ?: one.id,
                    detail = stringResource(if (one.needsNetwork) R.string.voz_con_internet else R.string.voz_sin_conexion),
                    selected = one.id == voice,
                ) { onSelect(one.id) }
            }
            item { TextButton(onClick = onMore, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.mas_voces)) } }
        }
    }
    when (asking) {
        Ask.MOBILE_DATA -> ConfirmDialog(
            title = stringResource(R.string.con_datos_moviles),
            text = stringResource(R.string.bajar_voces_con_datos, formatBytes((natural as? VoicesState.Absent)?.missing ?: naturalSize)),
            confirm = stringResource(R.string.descargar),
            onConfirm = actions.onDownload,
            onDismiss = { asking = null },
        )
        Ask.DELETE -> ConfirmDialog(
            title = stringResource(R.string.quitar_voces_naturales_pregunta),
            text = stringResource(R.string.quitar_voces_naturales_detalle, formatBytes(naturalSize)),
            confirm = stringResource(R.string.quitar),
            onConfirm = actions.onDelete,
            onDismiss = { asking = null },
        )
        null -> Unit
    }
}

private enum class Ask { MOBILE_DATA, DELETE }

/** «Voz 0 · mujer». */
@Composable
internal fun naturalName(number: Int): String =
    stringResource(R.string.voz_n_region, number, stringResource(if (number < NaturalEngine.WOMEN) R.string.voz_de_mujer else R.string.voz_de_hombre))

/** Todavía no están en el móvil: qué son, lo que ocupan y cómo va la descarga. */
@Composable
private fun NaturalOffer(state: VoicesState, size: Long, onCancel: () -> Unit, onDownload: () -> Unit) = Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.voces_naturales), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.voces_naturales_detalle, formatBytes(size)), style = MaterialTheme.typography.bodyMedium)
        if (state is VoicesState.Downloading) {
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            Text(stringResource(R.string.descargando_voces, (state.progress * 100).toInt()), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.cancelar)) }
        } else {
            if (state is VoicesState.Failed) Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            val left = (state as? VoicesState.Absent)?.missing?.takeIf { it < size }
            Button(onClick = onDownload, modifier = Modifier.align(Alignment.End)) {
                Text(if (left != null) stringResource(R.string.seguir_descargando, formatBytes(left)) else stringResource(R.string.descargar))
            }
        }
    }
}

@Composable
private fun VoiceHeader(text: String) =
    Text(text, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)

@Composable
private fun VoiceRow(title: String, detail: String?, selected: Boolean, onSelect: () -> Unit) = ListItem(
    leadingContent = { RadioButton(selected = selected, onClick = null) },
    headlineContent = { Text(title) },
    supportingContent = detail?.let { { Text(it) } },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
)
