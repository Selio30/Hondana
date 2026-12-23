@file:OptIn(ExperimentalReadiumApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.hondana.app.ui.reader

import dev.hondana.app.data.BookRepository
import dev.hondana.core.model.runCatchingCancellable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.hondana.app.data.BookFont
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.BookTextAlign
import dev.hondana.app.data.BookTheme
import dev.hondana.app.data.Dictionary
import dev.hondana.app.data.DictionaryProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.ColCount
import org.readium.r2.navigator.epub.css.Color as CssColor
import org.readium.r2.navigator.epub.css.Length
import org.readium.r2.navigator.epub.css.RsProperties
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.TextAlign
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.AbsoluteUrl
import java.io.File
import org.readium.r2.navigator.preferences.Color as ReadiumColor

// Configuración de Readium: fuentes, preferencias EPUB, menú de selección y enlaces externos.

internal fun registerBundledFonts(config: EpubNavigatorFragment.Configuration, customFontPath: String?) {
    val bundled = listOf(
        "Merriweather" to "fonts/Merriweather.ttf",
        "Noto Serif" to "fonts/NotoSerif.ttf",
        "Alice" to "fonts/Alice.ttf",
        "Comfortaa" to "fonts/Comfortaa.ttf",
        "Roboto" to "fonts/Roboto.ttf",
    )
    bundled.forEach { (family, path) ->
        config.addFontFamilyDeclaration(FontFamily(family)) {
            addFontFace { addSource(path) }
        }
    }
    if (!customFontPath.isNullOrBlank()) {
        val file = File(customFontPath)
        if (file.exists()) {
            config.addFontFamilyDeclaration(FontFamily("HondanaCustom")) {
                AbsoluteUrl(BookRepository.fontUrl(file))?.let { url -> addFontFace { addSource(url) } }
            }
        }
    }
}

internal fun selectionCallback(
    scope: CoroutineScope,
    navigator: () -> EpubNavigatorFragment?,
    bookLanguage: () -> String?,
    provider: () -> DictionaryProvider,
    onHighlight: (selection: Locator, withNote: Boolean) -> Unit,
) = object : ActionMode.Callback {
    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        menu.add(Menu.NONE, HIGHLIGHT_ITEM, 0, "Subrayar")
        menu.add(Menu.NONE, NOTE_ITEM, 1, "Nota")
        menu.add(Menu.NONE, COPY_ITEM, 2, "Copiar")
        menu.add(Menu.NONE, SHARE_ITEM, 3, "Compartir")
        menu.add(Menu.NONE, TRANSLATE_ITEM, 4, "Traducir")
        menu.add(Menu.NONE, DICTIONARY_ITEM, 5, "Diccionario")
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        if (item.itemId !in setOf(COPY_ITEM, SHARE_ITEM, DICTIONARY_ITEM, TRANSLATE_ITEM, HIGHLIGHT_ITEM, NOTE_ITEM)) return false
        val nav = navigator() ?: return false
        scope.launch {
            val selection = nav.currentSelection()?.locator
            if (item.itemId == HIGHLIGHT_ITEM || item.itemId == NOTE_ITEM) {
                selection?.let { onHighlight(it, item.itemId == NOTE_ITEM) }
                nav.clearSelection()
                return@launch
            }
            val text = selection?.text?.highlight.orEmpty().trim()
            val context = nav.requireContext()
            when (item.itemId) {
                COPY_ITEM -> context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Hondana", text))
                SHARE_ITEM -> context.startActivity(
                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null),
                )
                TRANSLATE_ITEM -> Dictionary.translateUrlFor(text, bookLanguage())?.let { url ->
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                }
                else -> Dictionary.urlFor(text, bookLanguage(), provider())?.let { url ->
                    CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
                }
            }
            nav.clearSelection()
        }
        mode.finish()
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) = Unit
}

internal fun openExternal(context: Context, url: AbsoluteUrl) {
    runCatchingCancellable { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url.toString())) }
}

internal fun BookSettings.toEpubPreferences(landscape: Boolean = false): EpubPreferences {
    val palette = theme.palette()
    val dark = theme.isDark
    return EpubPreferences(
        theme = when {
            keepBookColors -> Theme.LIGHT
            theme == BookTheme.LIGHT -> Theme.LIGHT
            theme == BookTheme.SEPIA || theme == BookTheme.SEPIA_CONTRAST -> Theme.SEPIA
            else -> Theme.DARK
        },
        backgroundColor = if (keepBookColors || dark || theme == BookTheme.SEPIA_CONTRAST) ReadiumColor(palette.background.toArgbInt()) else null,
        textColor = if (!keepBookColors && (dark || theme == BookTheme.SEPIA_CONTRAST)) ReadiumColor(palette.content.toArgbInt()) else null,
        fontSize = fontSize,
        fontWeight = fontWeight.takeIf { it != 1.0 },
        fontFamily = when (font) {
            BookFont.ORIGINAL -> null
            BookFont.MERRIWEATHER -> FontFamily("Merriweather")
            BookFont.NOTO_SERIF -> FontFamily("Noto Serif")
            BookFont.ALICE -> FontFamily("Alice")
            BookFont.COMFORTAA -> FontFamily("Comfortaa")
            BookFont.ROBOTO -> FontFamily("Roboto")
            BookFont.OPEN_DYSLEXIC -> FontFamily.OPEN_DYSLEXIC
            BookFont.SERIF -> FontFamily.SERIF
            BookFont.SANS -> FontFamily.SANS_SERIF
            BookFont.CUSTOM -> if (!customFontPath.isNullOrBlank()) FontFamily("HondanaCustom") else null
        },
        publisherStyles = false,
        lineHeight = lineHeight,
        pageMargins = margins,
        paragraphIndent = paragraphIndent.takeIf { it > 0.0 }, // 0: los que traiga el libro
        paragraphSpacing = paragraphSpacing.takeIf { it > 0.0 },
        textAlign = when (textAlign) {
            BookTextAlign.ORIGINAL -> null
            BookTextAlign.JUSTIFY -> TextAlign.JUSTIFY
            BookTextAlign.START, BookTextAlign.CENTER -> TextAlign.START // Readium no centra: lo alinea igual que a la izquierda
        },
        hyphens = hyphens,
        scroll = scroll,
        columnCount = if (twoColumns(landscape)) ColumnCount.TWO else ColumnCount.ONE,
    )
}

internal fun BookSettings.twoColumns(landscape: Boolean) = twoColumnsLandscape && landscape && !scroll

/** Lo que solo se puede decir al crear el lector: si cambia, hay que crear otro. */
internal fun BookSettings.fixedKey(landscape: Boolean): String =
    listOf(if (keepBookColors) theme.name else theme.isDark, customFontPath.orEmpty(), twoColumns(landscape)).joinToString("|")

internal fun BookSettings.rsProperties(landscape: Boolean): RsProperties {
    val palette = theme.palette()
    val dark = theme.isDark
    return RsProperties(
        // La hoja de estilos de Readium solo admite dos columnas en pantallas más anchas que la de un móvil en horizontal.
        colCount = if (twoColumns(landscape)) ColCount.TWO else null,
        colWidth = if (twoColumns(landscape)) Length.Rem(10.0) else null,
        textColor = CssColor.Int(palette.content.toArgbInt()),
        backgroundColor = CssColor.Int(palette.background.toArgbInt()),
        linkColor = CssColor.Int(if (dark) 0xFF63CAFF.toInt() else 0xFF0000EE.toInt()),
        visitedColor = CssColor.Int(if (dark) 0xFF0099E5.toInt() else 0xFF551A8B.toInt()),
        // Por defecto la selección es azul claro con el color del texto: ilegible con texto claro.
        selectionBackgroundColor = if (dark) CssColor.Int(0xFF2E5C8A.toInt()) else null,
        selectionTextColor = if (dark) CssColor.Int(0xFFFFFFFF.toInt()) else null,
        overrides = mapOf(
            // linkColor solo se aplica a libros sin estilos propios. En los demás, el navegador pinta los
            // enlaces de azul oscuro salvo que sepa que el fondo es oscuro (el libro puede cambiarlo).
            "color-scheme" to if (dark) "dark" else "light",
            // Parte las palabras que no caben en la línea («¡Aaaaaaaah!», una URL…): si se salen de la
            // columna ensanchan el capítulo y descuadran las páginas. Se hereda a todo el texto.
            "overflow-wrap" to "break-word",
        ),
    )
}

internal fun speedLabel(speed: Double): String =
    String.format(java.util.Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.').replace('.', ',')
