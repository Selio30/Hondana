package dev.hondana.app.ui.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.hondana.app.R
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

/** Elegir la voz de la lectura. Al tocar una se repite con ella la frase actual, para compararlas de oído. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceSheet(speech: SpeechUi, onSelect: (String?) -> Unit, onMore: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.navigationBarsPadding()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.voz), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.toca_una_voz_para_oirla),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { VoiceRow(stringResource(R.string.voz_predeterminada_del_movil), null, speech.voice == null) { onSelect(null) } }
            items(speech.voices, key = { it.id }) { voice ->
                VoiceRow(
                    title = voice.number?.let { stringResource(R.string.voz_n_region, it, voice.region) } ?: voice.id,
                    detail = stringResource(if (voice.needsNetwork) R.string.voz_con_internet else R.string.voz_sin_conexion),
                    selected = voice.id == speech.voice,
                ) { onSelect(voice.id) }
            }
            item { TextButton(onClick = onMore, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.mas_voces)) } }
        }
    }
}

@Composable
private fun VoiceRow(title: String, detail: String?, selected: Boolean, onSelect: () -> Unit) = ListItem(
    leadingContent = { RadioButton(selected = selected, onClick = null) },
    headlineContent = { Text(title) },
    supportingContent = detail?.let { { Text(it) } },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
)
